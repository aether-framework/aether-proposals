-- The schema of Aether Proposals as released in 0.1.0: every table, index, function and trigger the server keeps,
-- and the rows a new instance starts with. Later changes are migrations of their own, numbered above 1; this file is
-- never edited again.
--
-- Conventions that hold throughout:
-- * Ids are UUIDs chosen by the server; a version column carries the optimistic lock of its row.
-- * Times are TIMESTAMP WITH TIME ZONE.
-- * actor_kind ('person' or 'agent'), agent and agent_token record on every write whether the person acted themself
--   or an agent acted for them, under which name and with which token. agent_token has no foreign key: a token row
--   goes when its account goes, the history stays. Rows of tables that gained the marker late may have no kind, which
--   reads as the person who is named.
-- * person_id, author_id, actor_id and the like name accounts without a foreign key where a row is history that
--   outlives the account.
-- * What happened stays as it happened: triggers refuse to change or delete published versions, trail entries,
--   template versions, the traces of posts and decisions, and to delete proposals, posts and discussions.
-- * Columns stand in the order in which they joined their table, and a few constraints carry generated names
--   (table_checkN); both are kept as they were, so that every database has exactly the same schema.

-- =====================================================================================================================
-- History guards
-- =====================================================================================================================

-- Refuses any change to a row of history; the triggers below and in the later sections use it.
CREATE FUNCTION refuse_history_change() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION 'rows of % are never changed or deleted', TG_TABLE_NAME
        USING ERRCODE = 'restrict_violation';
END;
$$;

-- =====================================================================================================================
-- Accounts and the instance
-- =====================================================================================================================

-- An account. username is the person's handle: lower case, never changed. email is the confirmed address in lower case,
-- so one address names one account; absent for an account created through a provider that sent no verified address.
-- password_hash is absent for an account that signs in only with a passkey or a provider. instance_role is the role on
-- the instance (ADMINISTRATOR or MEMBER); roles in projects live elsewhere.
CREATE TABLE account (
    id               UUID                     PRIMARY KEY,
    username         VARCHAR(32)              NOT NULL,
    display_name     VARCHAR(100)             NOT NULL,
    email            VARCHAR(254),
    password_hash    VARCHAR(255),
    instance_role    VARCHAR(16)              NOT NULL,
    state            VARCHAR(16)              NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    last_sign_in_at  TIMESTAMP WITH TIME ZONE,
    version          BIGINT                   NOT NULL,
    CONSTRAINT uq_account_username UNIQUE (username),
    CONSTRAINT uq_account_email UNIQUE (email),
    CONSTRAINT ck_account_username CHECK (username = lower(username)),
    CONSTRAINT ck_account_email CHECK (email = lower(email)),
    CONSTRAINT ck_account_role CHECK (instance_role IN ('ADMINISTRATOR', 'MEMBER')),
    CONSTRAINT ck_account_state CHECK (state IN ('ACTIVE', 'DISABLED'))
);

-- Settings of the instance that the administrator changes at run time: one text value per name. The rows named lock.*
-- hold no setting; a transaction locks one to run a check-then-change alone (the first-run setup, the last
-- administrator), so they exist from the start. A new instance accepts no self-registration.
CREATE TABLE instance_setting (
    name           VARCHAR(64)              PRIMARY KEY,
    setting_value  TEXT                     NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_by     UUID
);

INSERT INTO instance_setting (name, setting_value, updated_at) VALUES ('lock.setup', '-', CURRENT_TIMESTAMP);
INSERT INTO instance_setting (name, setting_value, updated_at) VALUES ('lock.administrators', '-', CURRENT_TIMESTAMP);
INSERT INTO instance_setting (name, setting_value, updated_at) VALUES ('registration.mode', 'CLOSED',
    CURRENT_TIMESTAMP);

-- Tells whether the server's secret key is the one this database was set up with. check_value is an HMAC of a fixed
-- text under a key derived from the secret key, never the key itself. One row.
CREATE TABLE secret_key_check (
    id          smallint PRIMARY KEY CHECK (id = 1),
    check_value bytea       NOT NULL,
    checked_at  timestamptz NOT NULL
);

-- The tables of Spring Session JDBC: the browser sessions, indexed by the username of the signed-in person.
CREATE TABLE spring_session (
    primary_id             CHAR(36)      NOT NULL,
    session_id             CHAR(36)      NOT NULL,
    creation_time          BIGINT        NOT NULL,
    last_access_time       BIGINT        NOT NULL,
    max_inactive_interval  INT           NOT NULL,
    expiry_time            BIGINT        NOT NULL,
    principal_name         VARCHAR(100),
    CONSTRAINT spring_session_pk PRIMARY KEY (primary_id)
);

CREATE UNIQUE INDEX spring_session_ix1 ON spring_session (session_id);
CREATE INDEX spring_session_ix2 ON spring_session (expiry_time);
CREATE INDEX spring_session_ix3 ON spring_session (principal_name);

CREATE TABLE spring_session_attributes (
    session_primary_id  CHAR(36)      NOT NULL,
    attribute_name      VARCHAR(200)  NOT NULL,
    attribute_bytes     BYTEA         NOT NULL,
    CONSTRAINT spring_session_attributes_pk PRIMARY KEY (session_primary_id, attribute_name),
    CONSTRAINT spring_session_attributes_fk FOREIGN KEY (session_primary_id)
        REFERENCES spring_session (primary_id) ON DELETE CASCADE
);

-- The security log: entries are never changed, only pruned after the retention an administrator sets. Accounts are
-- named by id and by the username they had at the time, without foreign keys, so an entry outlives its account and
-- writing one never waits for a lock on an account. The details are a compact JSON object of short texts; they never
-- hold a secret.
CREATE TABLE security_event (
    id                BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
    occurred_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    kind              VARCHAR(48)              NOT NULL,
    actor_id          UUID,
    actor_username    VARCHAR(32),
    subject_id        UUID,
    subject_username  VARCHAR(32),
    address           VARCHAR(64),
    user_agent        VARCHAR(256),
    details           TEXT                     NOT NULL
);

CREATE INDEX ix_security_event_subject ON security_event (subject_id, id);
CREATE INDEX ix_security_event_actor ON security_event (actor_id, id);
CREATE INDEX ix_security_event_kind ON security_event (kind, id);
CREATE INDEX ix_security_event_time ON security_event (occurred_at);

-- ---------------------------------------------------------------------------------------------------------------------
-- Second factors: an authenticator app (TOTP), recovery codes, and passkeys (WebAuthn)
-- ---------------------------------------------------------------------------------------------------------------------

-- The authenticator app of an account: its shared secret, sealed with the server's secret key, and the last time step a
-- code was accepted for, so a code works once.
CREATE TABLE totp_secret (
    account_id  UUID                     PRIMARY KEY REFERENCES account (id) ON DELETE CASCADE,
    secret      TEXT                     NOT NULL,
    last_step   BIGINT                   NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- The recovery codes of an account: only a salted hash of each is stored; a used code keeps its row with used_at.
CREATE TABLE recovery_code (
    id          UUID                     PRIMARY KEY,
    account_id  UUID                     NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    code_hash   VARCHAR(200)             NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at     TIMESTAMP WITH TIME ZONE
);

CREATE INDEX ix_recovery_code_account ON recovery_code (account_id);

-- The tables of Spring Security's WebAuthn JDBC repositories, with the columns its queries use. A user entity is named
-- by the account's username, which never changes, and goes with the account.
CREATE TABLE user_entities (
    id            VARCHAR(1000) NOT NULL PRIMARY KEY,
    name          VARCHAR(32)   NOT NULL REFERENCES account (username) ON DELETE CASCADE,
    display_name  VARCHAR(200),
    CONSTRAINT uq_user_entities_name UNIQUE (name)
);

-- One passkey: its public key and what the authenticator said about it at registration.
CREATE TABLE user_credentials (
    credential_id                 VARCHAR(1000) NOT NULL PRIMARY KEY,
    user_entity_user_id           VARCHAR(1000) NOT NULL REFERENCES user_entities (id) ON DELETE CASCADE,
    public_key                    BYTEA         NOT NULL,
    signature_count               BIGINT,
    uv_initialized                BOOLEAN,
    backup_eligible               BOOLEAN       NOT NULL,
    authenticator_transports      VARCHAR(1000),
    public_key_credential_type    VARCHAR(100),
    backup_state                  BOOLEAN       NOT NULL,
    attestation_object            BYTEA,
    attestation_client_data_json  BYTEA,
    created                       TIMESTAMP,
    last_used                     TIMESTAMP,
    label                         VARCHAR(1000) NOT NULL
);

CREATE INDEX ix_user_credentials_user ON user_credentials (user_entity_user_id);

-- ---------------------------------------------------------------------------------------------------------------------
-- Sign-in through external providers
-- ---------------------------------------------------------------------------------------------------------------------

-- One sign-in provider, set up by an administrator. provider_key names it in addresses and never changes. type is
-- OIDC (any OpenID Connect provider: GitLab, Gitea, Forgejo, Codeberg, Keycloak ...) or GITHUB (plain OAuth 2.0 with
-- GitHub's user API). preset records which preset the provider was made from, for the administration's form. The client
-- secret is sealed with the server's secret key. The endpoints are resolved when the provider is saved (from the
-- discovery document, or from the fixed addresses of the type), so a typo fails in the form, not at sign-in.
-- allow_new_accounts lets a person without an account create one by signing in, as far as the instance's registration
-- mode allows it.
CREATE TABLE sign_in_provider (
    id                  UUID                     PRIMARY KEY,
    provider_key        VARCHAR(64)              NOT NULL,
    type                VARCHAR(16)              NOT NULL,
    preset              VARCHAR(32)              NOT NULL,
    label               VARCHAR(60)              NOT NULL,
    enabled             BOOLEAN                  NOT NULL,
    issuer              VARCHAR(500)             NOT NULL,
    client_id           VARCHAR(255)             NOT NULL,
    client_secret       TEXT,
    authorization_uri   VARCHAR(1000)            NOT NULL,
    token_uri           VARCHAR(1000)            NOT NULL,
    jwk_set_uri         VARCHAR(1000),
    user_info_uri       VARCHAR(1000),
    iss_parameter       BOOLEAN                  NOT NULL,
    allow_new_accounts  BOOLEAN                  NOT NULL,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    version             BIGINT                   NOT NULL,
    CONSTRAINT uq_sign_in_provider_key UNIQUE (provider_key),
    CONSTRAINT ck_sign_in_provider_type CHECK (type IN ('OIDC', 'GITHUB'))
);

-- An account's identity at a provider: the provider's issuer and its subject (the stable id it gives the person).
-- One identity belongs to one account, and an account has at most one identity per provider. Identities are only
-- connected by a person who is signed in, or when the account is created through the provider; never by e-mail.
CREATE TABLE account_identity (
    id              UUID                     PRIMARY KEY,
    account_id      UUID                     NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    provider_id     UUID                     NOT NULL REFERENCES sign_in_provider (id) ON DELETE CASCADE,
    issuer          VARCHAR(500)             NOT NULL,
    subject         VARCHAR(255)             NOT NULL,
    shown_name      VARCHAR(254),
    connected_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    last_used_at    TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_account_identity_subject UNIQUE (provider_id, issuer, subject),
    CONSTRAINT uq_account_identity_account UNIQUE (provider_id, account_id)
);

CREATE INDEX ix_account_identity_account ON account_identity (account_id);

-- ---------------------------------------------------------------------------------------------------------------------
-- Links sent by mail, and agent tokens
-- ---------------------------------------------------------------------------------------------------------------------

-- Links that set a password: the reset link somebody asks for by mail, and the link an administrator's new account gets
-- to set up its first way to sign in. Only the SHA-256 hash of the token is stored. A link works once (used_at) and
-- until expires_at; a newer link of the same purpose for the same account replaces the older ones, which are deleted.
CREATE TABLE password_link (
    id          UUID                     PRIMARY KEY,
    account_id  UUID                     NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    purpose     VARCHAR(16)              NOT NULL,
    token_hash  CHAR(64)                 NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_password_link_token UNIQUE (token_hash),
    CONSTRAINT ck_password_link_purpose CHECK (purpose IN ('RESET', 'SET_UP'))
);

CREATE INDEX ix_password_link_account ON password_link (account_id, purpose);

-- A change of an account's e-mail address that waits for its confirmation. The new address receives a link; only the
-- hash of the link's token is kept. One pending change per account: asking again replaces it.
CREATE TABLE email_change (
    account_id  uuid         PRIMARY KEY REFERENCES account (id) ON DELETE CASCADE,
    email       varchar(254) NOT NULL CHECK (email = lower(email)),
    token_hash  varchar(64)  NOT NULL UNIQUE,
    created_at  timestamptz  NOT NULL,
    expires_at  timestamptz  NOT NULL
);

-- Personal tokens through which agents act for their person on the MCP endpoint. Only the SHA-256 hash of a token is
-- stored; the token itself is shown once, when it is created. A token reads, or reads and writes, until it expires
-- (expires_at, optional) or its person revokes it (revoked_at); revoked tokens stay listed so the person can see what
-- ran in their name. last_used_at is refreshed at most once a minute.
CREATE TABLE agent_token (
    id            UUID                     PRIMARY KEY,
    account_id    UUID                     NOT NULL REFERENCES account (id) ON DELETE CASCADE,
    name          VARCHAR(60)              NOT NULL,
    scope         VARCHAR(8)               NOT NULL,
    token_hash    CHAR(64)                 NOT NULL,
    hint          VARCHAR(8)               NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at    TIMESTAMP WITH TIME ZONE,
    last_used_at  TIMESTAMP WITH TIME ZONE,
    revoked_at    TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_agent_token_hash UNIQUE (token_hash),
    CONSTRAINT ck_agent_token_scope CHECK (scope IN ('READ', 'WRITE')),
    CONSTRAINT ck_agent_token_expiry CHECK (expires_at IS NULL OR expires_at > created_at)
);

CREATE INDEX ix_agent_token_account ON agent_token (account_id, created_at);

-- Two live tokens of one person never share a name: the name is what the trail shows for the agent.
CREATE UNIQUE INDEX uq_agent_token_live_name ON agent_token (account_id, lower(name)) WHERE revoked_at IS NULL;

-- =====================================================================================================================
-- Mail
-- =====================================================================================================================

-- Mails waiting to be sent, and for a while those that were sent, given up or cancelled. A row is written in the same
-- transaction as what caused it, so a mail exists exactly when its cause does. CANCELLED marks a mail a guard stopped
-- before it was sent, because what it tells may no longer reach its recipient.
-- While a sender works on a row it holds a lease: next_try_at moves to the end of the lease and claim names the
-- sender. Only the holder of the claim may mark the row; a sender that stopped mid-way loses the row once the lease is
-- over, and another sends it again under the same Message-ID.
CREATE TABLE mail_outbox (
    id          uuid PRIMARY KEY,
    recipient   text        NOT NULL,
    language    text        NOT NULL,
    template    text        NOT NULL,
    category    text        NOT NULL CHECK (category IN ('TRANSACTIONAL', 'NOTIFICATION')),
    -- What stands in the places of the template: a JSON object of strings, encrypted with AES-GCM under a key derived
    -- from the server's secret key and bound to id and recipient (12 bytes nonce, then the encrypted text). Deleted
    -- once the mail is finished, so no link or code stays in the database longer than it is needed.
    contents    bytea,
    -- Mails of one thread share it in In-Reply-To and References; mails of one list share List-Id.
    thread      text,
    list_id     text,
    status      text        NOT NULL DEFAULT 'PENDING',
    tries       int         NOT NULL DEFAULT 0 CHECK (tries >= 0),
    claim       uuid,
    -- The kind of the last failure and the reply code of the mail server, never an address or what the server said.
    last_error  text,
    created_at  timestamptz NOT NULL,
    next_try_at timestamptz NOT NULL,
    expires_at  timestamptz NOT NULL,
    finished_at timestamptz,
    CONSTRAINT mail_outbox_status_check CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'CANCELLED')),
    CONSTRAINT mail_outbox_check CHECK ((status = 'PENDING') = (finished_at IS NULL)),
    CONSTRAINT mail_outbox_check1 CHECK ((status = 'PENDING') = (contents IS NOT NULL)),
    CONSTRAINT mail_outbox_check2 CHECK (status = 'PENDING' OR claim IS NULL)
);

CREATE INDEX mail_outbox_due ON mail_outbox (next_try_at) WHERE status = 'PENDING';
CREATE INDEX mail_outbox_finished ON mail_outbox (finished_at) WHERE status <> 'PENDING';

-- How each recipient wants notification mails: one by one at once, or gathered into a digest. Keyed by the address in
-- lower case; a recipient without a row gets them at once.
CREATE TABLE mail_delivery_mode (
    recipient_key text PRIMARY KEY,
    mode          text        NOT NULL CHECK (mode IN ('IMMEDIATE', 'DIGEST')),
    updated_at    timestamptz NOT NULL
);

-- Notifications waiting for the next digest of their recipient. digest_id names the outbox mail that carries them once
-- it is assembled; the item and that mail are written in one transaction, so an item is in exactly one digest.
CREATE TABLE mail_digest_item (
    id            uuid PRIMARY KEY,
    recipient_key text        NOT NULL,
    recipient     text        NOT NULL,
    language      text        NOT NULL,
    template      text        NOT NULL,
    -- The values of the notification, encrypted like mail_outbox.contents and bound to id and recipient_key; deleted
    -- once the item is in a digest.
    contents      bytea,
    created_at    timestamptz NOT NULL,
    -- The lifetime of the notification's mail; an item past it is left out of every digest and deleted.
    expires_at    timestamptz NOT NULL,
    digest_id     uuid REFERENCES mail_outbox (id) ON DELETE CASCADE,
    CHECK ((digest_id IS NULL) = (contents IS NOT NULL))
);

CREATE INDEX mail_digest_item_waiting ON mail_digest_item (recipient_key, created_at) WHERE digest_id IS NULL;
CREATE INDEX mail_digest_item_digest ON mail_digest_item (digest_id);

-- =====================================================================================================================
-- Projects and their templates
-- =====================================================================================================================

-- A project. It numbers its proposals itself: next_number is the number the next proposal gets. It only grows, inside
-- the transaction that creates the proposal, so a number is never given twice and never reused. The marker names who
-- created it (its owner, or an agent for them). description is what the project is about, shown in the list of
-- projects. archived_at: the owner archived it; it stays readable, nobody writes, positions or posts in it until it is
-- taken out of the archive. deleted_at: the owner deleted it; it disappears for everyone and its key stays taken.
-- Proposals, versions and the trail are never removed (their rows are immutable), so a deleted project is hidden, not
-- erased.
CREATE TABLE project (
    id               uuid        PRIMARY KEY,
    key              text        NOT NULL UNIQUE CHECK (key ~ '^[a-z][a-z0-9-]{1,39}$'),
    name             text        NOT NULL CHECK (length(name) BETWEEN 1 AND 120),
    visibility       text        NOT NULL CHECK (visibility IN ('public', 'private')),
    number_prefix    text        NOT NULL CHECK (number_prefix ~ '^[A-Z][A-Z0-9]{0,9}$'),
    number_width     integer     NOT NULL CHECK (number_width BETWEEN 1 AND 8),
    next_number      integer     NOT NULL DEFAULT 1 CHECK (next_number >= 1),
    owner_id         uuid        NOT NULL,
    template_version integer     NOT NULL CHECK (template_version >= 1),
    created_at       timestamptz NOT NULL,
    actor_kind       text        CHECK (actor_kind IN ('person', 'agent')),
    agent            text,
    agent_token      uuid,
    description      text        CHECK (description IS NULL OR char_length(description) BETWEEN 1 AND 500),
    archived_at      timestamptz,
    deleted_at       timestamptz,
    CONSTRAINT project_marker_check CHECK (
        (actor_kind IS NULL AND agent IS NULL AND agent_token IS NULL)
        OR ((actor_kind = 'agent') = (agent IS NOT NULL) AND (agent_token IS NULL OR actor_kind = 'agent')))
);

-- A project's counter only grows.
CREATE FUNCTION refuse_number_reuse() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.next_number < OLD.next_number THEN
        RAISE EXCEPTION 'the proposal numbers of a project are never given again'
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER project_numbers_only_grow
    BEFORE UPDATE OF next_number ON project
    FOR EACH ROW EXECUTE FUNCTION refuse_number_reuse();

-- Every version of a project's template, kept for good: proposals name the version they were written for.
-- definition and changes are JSON in the format numbered by format. The marker names who published it.
CREATE TABLE template_version (
    project_id  uuid        NOT NULL REFERENCES project (id),
    version     integer     NOT NULL CHECK (version >= 1),
    format      integer     NOT NULL CHECK (format >= 1),
    definition  jsonb       NOT NULL,
    changes     jsonb       NOT NULL,
    created_at  timestamptz NOT NULL,
    created_by  uuid        NOT NULL,
    actor_kind  text        CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    agent_token uuid,
    PRIMARY KEY (project_id, version),
    CONSTRAINT template_version_marker_check CHECK (
        (actor_kind IS NULL AND agent IS NULL AND agent_token IS NULL)
        OR ((actor_kind = 'agent') = (agent IS NOT NULL) AND (agent_token IS NULL OR actor_kind = 'agent')))
);

CREATE TRIGGER template_version_is_immutable
    BEFORE UPDATE OR DELETE ON template_version
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER template_version_is_kept
    BEFORE TRUNCATE ON template_version
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

-- The current template version of a project exists; checked at commit, since both rows are written together.
ALTER TABLE project
    ADD CONSTRAINT project_template_exists FOREIGN KEY (id, template_version)
        REFERENCES template_version (project_id, version) DEFERRABLE INITIALLY DEFERRED;

-- The people who decide on the project's proposals.
CREATE TABLE project_decider (
    project_id uuid NOT NULL REFERENCES project (id),
    person_id  uuid NOT NULL,
    PRIMARY KEY (project_id, person_id)
);

-- Every change of a project's deciders, with who made it and the deciders it left; written once, never changed.
-- The first change of a project has seq 1; creating the project is not a change.
CREATE TABLE project_decider_change (
    project_id  uuid        NOT NULL REFERENCES project (id),
    seq         integer     NOT NULL CHECK (seq >= 1),
    at          timestamptz NOT NULL,
    actor_id    uuid        NOT NULL,
    actor_kind  text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    agent_token uuid,
    deciders    uuid[]      NOT NULL,
    PRIMARY KEY (project_id, seq),
    CHECK ((actor_kind = 'agent') = (agent IS NOT NULL)),
    CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

CREATE TRIGGER project_decider_change_is_immutable
    BEFORE UPDATE OR DELETE ON project_decider_change
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER project_decider_change_is_kept
    BEFORE TRUNCATE ON project_decider_change
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

-- The people the owner added to a project besides its deciders. In a private project they read it; members also
-- write, take positions and post there. In a public project the role only says who belongs to it.
CREATE TABLE project_member (
    project_id uuid        NOT NULL REFERENCES project (id),
    person_id  uuid        NOT NULL,
    role       text        NOT NULL CHECK (role IN ('reader', 'member')),
    added_at   timestamptz NOT NULL,
    added_by   uuid        NOT NULL,
    PRIMARY KEY (project_id, person_id)
);

-- The project the start page opens: at most one row, chosen by an administrator. Deleting the project removes the
-- choice with it, so the start page never points at a project that is gone.
CREATE TABLE default_project (
    singleton   boolean     PRIMARY KEY DEFAULT true CHECK (singleton),
    project_id  uuid        NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    updated_at  timestamptz NOT NULL,
    updated_by  uuid
);

-- =====================================================================================================================
-- Registration and invitations
-- =====================================================================================================================

-- A registration waiting for its e-mail confirmation. The account is created when the link in the mail is opened, so an
-- unconfirmed address holds no account and no username. Only the SHA-256 hash of the token is stored. A newer
-- registration for the same address replaces the older one, so the last mail sent is the one that works. used_at marks
-- a confirmed registration; a token works once.
CREATE TABLE registration (
    id             UUID                     PRIMARY KEY,
    email          VARCHAR(254)             NOT NULL,
    username       VARCHAR(32)              NOT NULL,
    display_name   VARCHAR(100)             NOT NULL,
    password_hash  VARCHAR(255)             NOT NULL,
    token_hash     CHAR(64)                 NOT NULL,
    invitation_id  UUID,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at        TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_registration_token UNIQUE (token_hash),
    CONSTRAINT ck_registration_email CHECK (email = lower(email))
);

CREATE INDEX ix_registration_email ON registration (email);

-- An invitation sent to an address. Only the SHA-256 hash of the token is stored. It ends when an account is created
-- with it, when it is withdrawn, or when it expires. An invitation sent from a project's members brings the person into
-- that project: it names the project and the role, and the account it creates joins the project in the same
-- transaction. An invitation without a project only creates the account. A newer invitation for the same address and
-- the same project (or for no project) replaces the older one; invitations for different projects stay open side by
-- side, and the account takes all of them.
CREATE TABLE invitation (
    id            UUID                     PRIMARY KEY,
    email         VARCHAR(254)             NOT NULL,
    token_hash    CHAR(64)                 NOT NULL,
    created_by    UUID                     REFERENCES account (id) ON DELETE SET NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at       TIMESTAMP WITH TIME ZONE,
    used_by       UUID                     REFERENCES account (id) ON DELETE SET NULL,
    withdrawn_at  TIMESTAMP WITH TIME ZONE,
    project_id    uuid                     REFERENCES project (id),
    project_role  text                     CHECK (project_role IN ('reader', 'member')),
    CONSTRAINT uq_invitation_token UNIQUE (token_hash),
    CONSTRAINT ck_invitation_email CHECK (email = lower(email)),
    CONSTRAINT ck_invitation_project CHECK ((project_id IS NULL) = (project_role IS NULL))
);

CREATE INDEX ix_invitation_email ON invitation (email);
CREATE INDEX ix_invitation_project ON invitation (project_id)
    WHERE project_id IS NOT NULL AND used_at IS NULL AND withdrawn_at IS NULL;

-- =====================================================================================================================
-- Proposals
-- =====================================================================================================================

-- A proposal holds one shared draft: the text its authors edit between versions. draft_version counts the saves; a
-- save names the count it started from and is refused if the draft changed since, so no save overwrites another
-- unseen. head_revision is the number of the newest published version, 0 before the first. A proposal is never
-- deleted (its number would be lost) and never gets another number or project.
CREATE TABLE proposal (
    id                     uuid        PRIMARY KEY,
    project_id             uuid        NOT NULL REFERENCES project (id),
    number                 integer     NOT NULL CHECK (number >= 1),
    title                  text        NOT NULL,
    state                  text        NOT NULL,
    state_entered_at       timestamptz NOT NULL,
    head_revision          integer     NOT NULL DEFAULT 0 CHECK (head_revision >= 0),
    draft                  jsonb       NOT NULL,
    draft_format           integer     NOT NULL CHECK (draft_format >= 1),
    draft_template_version integer     NOT NULL CHECK (draft_template_version >= 1),
    draft_version          bigint      NOT NULL DEFAULT 1 CHECK (draft_version >= 1),
    draft_updated_at       timestamptz NOT NULL,
    draft_updated_by       uuid        NOT NULL,
    created_at             timestamptz NOT NULL,
    created_by             uuid        NOT NULL,
    UNIQUE (project_id, number)
);

CREATE INDEX proposal_project_state ON proposal (project_id, state);

CREATE TRIGGER proposal_is_kept
    BEFORE DELETE ON proposal
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER proposal_is_kept_all
    BEFORE TRUNCATE ON proposal
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER proposal_number_is_fixed
    BEFORE UPDATE OF number, project_id ON proposal
    FOR EACH ROW WHEN (OLD.number IS DISTINCT FROM NEW.number OR OLD.project_id IS DISTINCT FROM NEW.project_id)
    EXECUTE FUNCTION refuse_history_change();

-- The authors of a proposal, in the order they joined.
CREATE TABLE proposal_author (
    proposal_id uuid        NOT NULL REFERENCES proposal (id),
    person_id   uuid        NOT NULL,
    added_at    timestamptz NOT NULL,
    PRIMARY KEY (proposal_id, person_id)
);

-- A published version: a full snapshot of the text, never changed afterwards.
CREATE TABLE revision (
    proposal_id      uuid        NOT NULL REFERENCES proposal (id),
    number           integer     NOT NULL CHECK (number >= 1),
    template_version integer     NOT NULL CHECK (template_version >= 1),
    format           integer     NOT NULL CHECK (format >= 1),
    content          jsonb       NOT NULL,
    message          text        NOT NULL,
    author_id        uuid        NOT NULL,
    actor_kind       text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent            text,
    created_at       timestamptz NOT NULL,
    agent_token      uuid,
    PRIMARY KEY (proposal_id, number),
    CONSTRAINT revision_check CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

CREATE TRIGGER revision_is_immutable
    BEFORE UPDATE OR DELETE ON revision
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER revision_is_kept
    BEFORE TRUNCATE ON revision
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

-- A person's position as set on a version: support, concern or objection, or withdrawn. A position counts on later
-- versions until the person withdraws it or sets a new one, so a row with 'withdrawn' ends an earlier position.
CREATE TABLE proposal_position (
    proposal_id uuid        NOT NULL,
    revision    integer     NOT NULL,
    person_id   uuid        NOT NULL,
    stance      text        NOT NULL CHECK (stance IN ('support', 'concern', 'objection', 'withdrawn')),
    actor_kind  text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    set_at      timestamptz NOT NULL,
    agent_token uuid,
    PRIMARY KEY (proposal_id, revision, person_id),
    FOREIGN KEY (proposal_id, revision) REFERENCES revision (proposal_id, number),
    CONSTRAINT proposal_position_check CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

-- The decision trail: one entry per state change (and one for the creation), numbered per proposal from 1, never
-- changed or deleted. open_positions lists the concerns and objections held on the version at that moment. Besides
-- state changes the trail records renames, asks and their declines, states set by an import ('imported'), and review
-- rounds: their opening, every change of their end date and their closing when the proposal leaves review.
CREATE TABLE trail_entry (
    proposal_id      uuid        NOT NULL REFERENCES proposal (id),
    seq              integer     NOT NULL CHECK (seq >= 1),
    kind             text        NOT NULL,
    at               timestamptz NOT NULL,
    actor_id         uuid        NOT NULL,
    actor_kind       text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent            text,
    from_state       text,
    to_state         text        NOT NULL,
    reason           text        NOT NULL,
    revision         integer,
    template_version integer     NOT NULL,
    open_positions   jsonb       NOT NULL,
    agent_token      uuid,
    PRIMARY KEY (proposal_id, seq),
    CONSTRAINT trail_entry_kind_check
        CHECK (kind IN ('created', 'transition', 'renamed', 'asked', 'imported', 'review-opened', 'review-extended',
                        'review-closed', 'ask-declined')),
    CONSTRAINT trail_entry_check CHECK ((kind = 'created') = (from_state IS NULL)),
    CONSTRAINT trail_entry_check1 CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

CREATE TRIGGER trail_entry_is_immutable
    BEFORE UPDATE OR DELETE ON trail_entry
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER trail_entry_is_kept
    BEFORE TRUNCATE ON trail_entry
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

-- The newest version of a proposal each person has seen, so the page can tell what is new since their last visit.
-- It only grows.
CREATE TABLE proposal_seen (
    proposal_id uuid        NOT NULL REFERENCES proposal (id),
    person_id   uuid        NOT NULL,
    version     integer     NOT NULL CHECK (version >= 1),
    seen_at     timestamptz NOT NULL,
    PRIMARY KEY (proposal_id, person_id)
);

-- =====================================================================================================================
-- Proposals as files
-- =====================================================================================================================

-- A project's exchange format, JSON in the version numbered by format. A project without a row uses the format
-- derived from its template. The marker names who last changed it.
CREATE TABLE exchange_format (
    project_id  uuid        PRIMARY KEY REFERENCES project (id),
    format      integer     NOT NULL CHECK (format >= 1),
    definition  jsonb       NOT NULL,
    updated_at  timestamptz NOT NULL,
    updated_by  uuid        NOT NULL,
    actor_kind  text        CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    agent_token uuid,
    CONSTRAINT exchange_format_marker_check CHECK (
        (actor_kind IS NULL AND agent IS NULL AND agent_token IS NULL)
        OR ((actor_kind = 'agent') = (agent IS NOT NULL) AND (agent_token IS NULL OR actor_kind = 'agent')))
);

-- Files kept as they were last imported: the index file, whose table the export writes anew, and companions such as
-- a template file, which the export writes unchanged. The marker names who last imported it.
CREATE TABLE exchange_file (
    project_id  uuid        NOT NULL REFERENCES project (id),
    name        text        NOT NULL CHECK (name ~ '^[A-Za-z0-9][A-Za-z0-9._-]{0,99}$'),
    content     bytea       NOT NULL,
    updated_at  timestamptz NOT NULL,
    updated_by  uuid        NOT NULL,
    actor_kind  text        CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    agent_token uuid,
    PRIMARY KEY (project_id, name),
    CONSTRAINT exchange_file_marker_check CHECK (
        (actor_kind IS NULL AND agent IS NULL AND agent_token IS NULL)
        OR ((actor_kind = 'agent') = (agent IS NOT NULL) AND (agent_token IS NULL OR actor_kind = 'agent')))
);

-- Per proposal, where the last import that wrote it or found it equal left it: the file's text (SHA-256 of its UTF-8
-- bytes with LF line endings) and the proposal's newest version, draft save count and state. A later import changes
-- the proposal only while it is still as the import left it; if both the proposal and the file changed since, the
-- file is refused as a conflict and nothing is overwritten.
CREATE TABLE exchange_sync (
    proposal_id   uuid        PRIMARY KEY REFERENCES proposal (id),
    file_name     text        NOT NULL,
    file_sha256   text        NOT NULL CHECK (file_sha256 ~ '^[0-9a-f]{64}$'),
    revision      integer     NOT NULL CHECK (revision >= 0),
    draft_version bigint      NOT NULL CHECK (draft_version >= 1),
    state         text        NOT NULL,
    synced_at     timestamptz NOT NULL
);

-- Every proposal file text the server has handed out in an export or taken in by an import, with the proposal's
-- newest version, draft save count and state at that moment. An edited file is compared with these texts: a part the
-- file changes may replace the proposal's text only while every known text of that proposal agrees with the
-- proposal in that part, so a file made from an older text never undoes a change made here since. A file whose text
-- is one of these, unchanged, tells exactly which moment it comes from.
CREATE TABLE exchange_base (
    proposal_id   uuid        NOT NULL REFERENCES proposal (id),
    file_sha256   text        NOT NULL CHECK (file_sha256 ~ '^[0-9a-f]{64}$'),
    file_text     text        NOT NULL,
    revision      integer     NOT NULL CHECK (revision >= 0),
    draft_version bigint      NOT NULL CHECK (draft_version >= 1),
    state         text        NOT NULL,
    recorded_at   timestamptz NOT NULL,
    PRIMARY KEY (proposal_id, file_sha256)
);

-- =====================================================================================================================
-- Discussions
-- =====================================================================================================================

-- The numbers of a project's discussions; next_number only grows. Topics and proposal discussions share them.
CREATE TABLE discussion_numbering (
    project_id  uuid    PRIMARY KEY REFERENCES project (id),
    next_number integer NOT NULL CHECK (next_number >= 1)
);

-- A discussion. A topic has a title and no proposal; a proposal discussion has its proposal and no title.
-- phase: open; decided (a decision was posted, later posts are marked); closed (a decision was posted and the template
-- closes the discussion). last_seq is the number of the newest post; the row is the lock that numbers posts. The
-- resolved_* columns carry the newest resolution of a topic, with the marker of who resolved or reopened it.
CREATE TABLE discussion (
    id                   uuid        PRIMARY KEY,
    project_id           uuid        NOT NULL REFERENCES project (id),
    number               integer     NOT NULL CHECK (number >= 1),
    kind                 text        NOT NULL CHECK (kind IN ('topic', 'proposal')),
    proposal_id          uuid        UNIQUE REFERENCES proposal (id),
    title                text        CHECK (title IS NULL OR length(title) BETWEEN 1 AND 200),
    phase                text        NOT NULL DEFAULT 'open' CHECK (phase IN ('open', 'decided', 'closed')),
    last_seq             integer     NOT NULL DEFAULT 0 CHECK (last_seq >= 0),
    resolved_at          timestamptz,
    resolved_by          uuid,
    resolved_note        text,
    promoted_to          uuid        UNIQUE REFERENCES proposal (id),
    origin_id            uuid        REFERENCES discussion (id),
    created_at           timestamptz NOT NULL,
    created_by           uuid        NOT NULL,
    actor_kind           text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent                text,
    agent_token          uuid,
    resolved_actor_kind  text        CHECK (resolved_actor_kind IN ('person', 'agent')),
    resolved_agent       text,
    resolved_agent_token uuid,
    UNIQUE (project_id, number),
    CONSTRAINT discussion_check CHECK ((kind = 'proposal') = (proposal_id IS NOT NULL)),
    CONSTRAINT discussion_check1 CHECK ((kind = 'topic') = (title IS NOT NULL)),
    CONSTRAINT discussion_check2 CHECK (kind = 'topic' OR (promoted_to IS NULL AND resolved_at IS NULL)),
    CONSTRAINT discussion_check3 CHECK (kind = 'proposal' OR phase = 'open'),
    CONSTRAINT discussion_check4 CHECK ((resolved_at IS NULL) = (resolved_by IS NULL)),
    CONSTRAINT discussion_check5 CHECK (agent_token IS NULL OR actor_kind = 'agent'),
    CONSTRAINT discussion_resolved_marker_check CHECK (
        (resolved_actor_kind IS NULL AND resolved_agent IS NULL AND resolved_agent_token IS NULL)
        OR (resolved_by IS NOT NULL AND (resolved_actor_kind = 'agent') = (resolved_agent IS NOT NULL)
            AND (resolved_agent_token IS NULL OR resolved_actor_kind = 'agent')))
);

CREATE INDEX discussion_project_kind ON discussion (project_id, kind, number);

-- A post. seq numbers the posts of a discussion from 1. reply_to names the post it answers (one level), and
-- reply_version the wording of that post that stood when the reply was written, so the line above the reply keeps
-- showing the words that were answered when that post is edited later.
-- kind: comment; review (the announcement of a review round); decision (the decision post).
-- version counts the wordings; post_version keeps every one of them, the first included.
-- The anchor columns are all set or all null: section key, the version quoted from, the character range in that
-- version's section, the quote and up to 32 characters of context on each side.
-- concern: null for no concern; open; resolved by its raiser; overruled in a decision (concern_decision = its seq).
-- addressed_in: an author's mark that the post was answered in that version of the proposal. The addressed_* and
-- concern_* markers name who set the newest mark and who settled the concern.
-- A post may quote an earlier post of the same discussion: the quoted post's number, the wording the words were taken
-- from, and the words themselves, copied when the quoting post was written and never changed. A reader compares
-- quoted_version with the quoted post's version to see that the original reads differently now.
CREATE TABLE post (
    id                      uuid        PRIMARY KEY,
    discussion_id           uuid        NOT NULL REFERENCES discussion (id),
    seq                     integer     NOT NULL CHECK (seq >= 1),
    kind                    text        NOT NULL CHECK (kind IN ('comment', 'review', 'decision')),
    reply_to                integer,
    author_id               uuid        NOT NULL,
    actor_kind              text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent                   text,
    body                    text        NOT NULL,
    version                 integer     NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_at              timestamptz NOT NULL,
    edited_at               timestamptz,
    after_decision          boolean     NOT NULL,
    anchor_section          text,
    anchor_revision         integer,
    anchor_start            integer,
    anchor_end              integer,
    anchor_quote            text,
    anchor_prefix           text,
    anchor_suffix           text,
    concern                 text        CHECK (concern IN ('open', 'resolved', 'overruled')),
    concern_note            text,
    concern_revision        integer,
    concern_at              timestamptz,
    concern_by              uuid,
    concern_decision        integer,
    addressed_in            integer,
    addressed_note          text,
    addressed_by            uuid,
    addressed_at            timestamptz,
    hidden_at               timestamptz,
    hidden_by               uuid,
    hidden_reason           text,
    agent_token             uuid,
    addressed_actor_kind    text,
    addressed_agent         text,
    addressed_agent_token   uuid,
    concern_actor_kind      text        CHECK (concern_actor_kind IN ('person', 'agent')),
    concern_agent           text,
    concern_agent_token     uuid,
    quoted_seq              integer,
    quoted_version          integer,
    quoted_excerpt          text,
    reply_version           integer,
    UNIQUE (discussion_id, seq),
    FOREIGN KEY (discussion_id, reply_to) REFERENCES post (discussion_id, seq),
    CONSTRAINT post_quoted_post FOREIGN KEY (discussion_id, quoted_seq) REFERENCES post (discussion_id, seq),
    CONSTRAINT post_check CHECK (reply_to IS NULL OR reply_to < seq),
    CONSTRAINT post_check1 CHECK ((anchor_section IS NULL) = (anchor_quote IS NULL)
        AND (anchor_section IS NULL) = (anchor_revision IS NULL)
        AND (anchor_section IS NULL) = (anchor_start IS NULL)
        AND (anchor_section IS NULL) = (anchor_end IS NULL)
        AND (anchor_section IS NULL) = (anchor_prefix IS NULL)
        AND (anchor_section IS NULL) = (anchor_suffix IS NULL)),
    CONSTRAINT post_check2 CHECK (anchor_start IS NULL OR (anchor_start >= 0 AND anchor_end > anchor_start)),
    CONSTRAINT post_check3 CHECK ((concern IS NULL OR concern = 'open') = (concern_at IS NULL)),
    CONSTRAINT post_check4 CHECK ((concern = 'overruled') = (concern_decision IS NOT NULL)),
    CONSTRAINT post_check5 CHECK ((hidden_at IS NULL) = (hidden_by IS NULL)
        AND (hidden_at IS NULL) = (hidden_reason IS NULL)),
    CONSTRAINT post_check6 CHECK ((addressed_in IS NULL) = (addressed_at IS NULL)),
    CONSTRAINT post_check7 CHECK (agent_token IS NULL OR actor_kind = 'agent'),
    CONSTRAINT post_addressed_actor_kind_check1 CHECK (addressed_actor_kind IN ('person', 'agent')),
    CONSTRAINT post_addressed_by_marker_check CHECK (
        (addressed_actor_kind IS NULL AND addressed_agent IS NULL AND addressed_agent_token IS NULL)
        OR (addressed_by IS NOT NULL AND (addressed_actor_kind = 'agent') = (addressed_agent IS NOT NULL)
            AND (addressed_agent_token IS NULL OR addressed_actor_kind = 'agent'))),
    CONSTRAINT post_concern_by_marker_check CHECK (
        (concern_actor_kind IS NULL AND concern_agent IS NULL AND concern_agent_token IS NULL)
        OR (concern_by IS NOT NULL AND (concern_actor_kind = 'agent') = (concern_agent IS NOT NULL)
            AND (concern_agent_token IS NULL OR concern_actor_kind = 'agent'))),
    CONSTRAINT post_quoted_complete CHECK ((quoted_seq IS NULL) = (quoted_version IS NULL)
        AND (quoted_seq IS NULL) = (quoted_excerpt IS NULL)),
    CONSTRAINT post_quoted_earlier CHECK (quoted_seq IS NULL OR (quoted_seq < seq
        AND quoted_version >= 1 AND length(quoted_excerpt) BETWEEN 1 AND 5001)),
    CONSTRAINT post_reply_version CHECK ((reply_to IS NULL) = (reply_version IS NULL)
        AND (reply_version IS NULL OR reply_version >= 1))
);

-- Every wording of a post, the first included; written once, never changed.
CREATE TABLE post_version (
    post_id     uuid        NOT NULL REFERENCES post (id),
    version     integer     NOT NULL CHECK (version >= 1),
    body        text        NOT NULL,
    at          timestamptz NOT NULL,
    actor_id    uuid        NOT NULL,
    actor_kind  text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    agent_token uuid,
    PRIMARY KEY (post_id, version),
    CONSTRAINT post_version_check1 CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

-- The moderation trace: every hide and restore with who, when and why; written once, never changed.
CREATE TABLE post_moderation (
    post_id     uuid        NOT NULL REFERENCES post (id),
    seq         integer     NOT NULL CHECK (seq >= 1),
    action      text        NOT NULL CHECK (action IN ('hidden', 'restored')),
    at          timestamptz NOT NULL,
    actor_id    uuid        NOT NULL,
    actor_kind  text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    reason      text        NOT NULL,
    agent_token uuid,
    PRIMARY KEY (post_id, seq),
    CONSTRAINT post_moderation_check CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

-- The resolution trace of a topic: every resolve and reopen with who, when and the note; written once, never changed.
-- The resolved_* columns of the discussion carry only the newest state.
CREATE TABLE discussion_resolution (
    discussion_id uuid        NOT NULL REFERENCES discussion (id),
    seq           integer     NOT NULL CHECK (seq >= 1),
    resolved      boolean     NOT NULL,
    at            timestamptz NOT NULL,
    actor_id      uuid        NOT NULL,
    note          text        NOT NULL,
    actor_kind    text        CHECK (actor_kind IN ('person', 'agent')),
    agent         text,
    agent_token   uuid,
    PRIMARY KEY (discussion_id, seq),
    CONSTRAINT discussion_resolution_marker_check CHECK (
        (actor_kind IS NULL AND agent IS NULL AND agent_token IS NULL)
        OR ((actor_kind = 'agent') = (agent IS NOT NULL) AND (agent_token IS NULL OR actor_kind = 'agent')))
);

-- Every "answered in version N" mark of a post with its note; written once, never changed. The addressed_* columns of
-- the post carry only the newest mark.
CREATE TABLE post_addressed (
    post_id     uuid        NOT NULL REFERENCES post (id),
    seq         integer     NOT NULL CHECK (seq >= 1),
    revision    integer     NOT NULL CHECK (revision >= 1),
    note        text        NOT NULL,
    at          timestamptz NOT NULL,
    actor_id    uuid        NOT NULL,
    actor_kind  text        CHECK (actor_kind IN ('person', 'agent')),
    agent       text,
    agent_token uuid,
    PRIMARY KEY (post_id, seq),
    CONSTRAINT post_addressed_marker_check CHECK (
        (actor_kind IS NULL AND agent IS NULL AND agent_token IS NULL)
        OR ((actor_kind = 'agent') = (agent IS NOT NULL) AND (agent_token IS NULL OR actor_kind = 'agent')))
);

-- A position on a version reaches the proposal's authors as news of its own, with its stance, its version and its
-- reason. The reason is written into the discussion as a post; that post is marked here, so it is told once, as the
-- position, and not again as a plain post.
CREATE TABLE position_post (
    post_id uuid PRIMARY KEY REFERENCES post (id) ON DELETE CASCADE,
    stance  text NOT NULL CHECK (stance IN ('support', 'concern', 'objection'))
);

-- The review rounds of a proposal discussion, numbered from 1. post_seq is the announcement, absent for a round that
-- opened by itself when the proposal entered a state of kind review (the page writes its line in the reader's
-- language from the round's fields); revision is absent when the proposal entered review before its first version.
-- ends_on is the end date, changed only by an extension, which also writes a line into the proposal's trail. A newer
-- round closes the older. The marker names who opened the round.
CREATE TABLE review_round (
    discussion_id uuid        NOT NULL REFERENCES discussion (id),
    round         integer     NOT NULL CHECK (round >= 1),
    post_seq      integer,
    revision      integer     CHECK (revision >= 1),
    opened_at     timestamptz NOT NULL,
    opened_by     uuid        NOT NULL,
    ends_on       date        NOT NULL,
    closed        boolean     NOT NULL DEFAULT false,
    actor_kind    text        NOT NULL DEFAULT 'person' CHECK (actor_kind IN ('person', 'agent')),
    agent         text,
    agent_token   uuid,
    PRIMARY KEY (discussion_id, round),
    FOREIGN KEY (discussion_id, post_seq) REFERENCES post (discussion_id, seq),
    CONSTRAINT review_round_check CHECK ((actor_kind = 'agent') = (agent IS NOT NULL)),
    CONSTRAINT review_round_check1 CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

CREATE UNIQUE INDEX review_round_one_open ON review_round (discussion_id) WHERE NOT closed;

-- Every change of a round's end date: the old and the new date, who, when, why, and the trail entry written with it.
CREATE TABLE review_extension (
    discussion_id uuid        NOT NULL,
    round         integer     NOT NULL,
    seq           integer     NOT NULL CHECK (seq >= 1),
    old_ends_on   date        NOT NULL,
    new_ends_on   date        NOT NULL,
    at            timestamptz NOT NULL,
    actor_id      uuid        NOT NULL,
    actor_kind    text        NOT NULL CHECK (actor_kind IN ('person', 'agent')),
    agent         text,
    reason        text        NOT NULL,
    proposal_id   uuid        NOT NULL,
    trail_seq     integer     NOT NULL,
    agent_token   uuid,
    PRIMARY KEY (discussion_id, round, seq),
    FOREIGN KEY (discussion_id, round) REFERENCES review_round (discussion_id, round),
    FOREIGN KEY (proposal_id, trail_seq) REFERENCES trail_entry (proposal_id, seq),
    CONSTRAINT review_extension_check CHECK (agent_token IS NULL OR actor_kind = 'agent')
);

-- A decision: the fixed-shape content of a decision post, written with the state change in one transaction and
-- never changed. trail_seq is the trail entry of the state change. answers is a JSON array of objects with
-- "person" (who raised the concern or holds the position) and "answer"; an answer to a concern post adds "post"
-- (its seq) and "postVersion" (the wording answered), an answer to a held position adds "stance" and "revision".
-- revision is null when the proposal had no published version yet, as when an unpublished draft is withdrawn. reason
-- may be empty: a decision gives one only where the template asks for a note on its move, and the template's rules
-- check the note when the move is made.
CREATE TABLE decision (
    discussion_id uuid        NOT NULL REFERENCES discussion (id),
    post_seq      integer     NOT NULL,
    proposal_id   uuid        NOT NULL REFERENCES proposal (id),
    trail_seq     integer     NOT NULL,
    from_state    text        NOT NULL,
    to_state      text        NOT NULL,
    revision      integer     CHECK (revision >= 1),
    reviewed      text        NOT NULL,
    outcome       text        NOT NULL,
    reason        text        NOT NULL,
    answers       jsonb       NOT NULL,
    PRIMARY KEY (discussion_id, post_seq),
    FOREIGN KEY (discussion_id, post_seq) REFERENCES post (discussion_id, seq),
    FOREIGN KEY (proposal_id, trail_seq) REFERENCES trail_entry (proposal_id, seq),
    FOREIGN KEY (proposal_id, revision) REFERENCES revision (proposal_id, number)
);

-- How far a person has read a discussion: the seq of the last post read. It only grows.
CREATE TABLE discussion_read (
    discussion_id uuid        NOT NULL REFERENCES discussion (id),
    person_id     uuid        NOT NULL,
    last_seq      integer     NOT NULL CHECK (last_seq >= 0),
    read_at       timestamptz NOT NULL,
    PRIMARY KEY (discussion_id, person_id)
);

-- The database itself keeps what was written: posts and discussions are never deleted; versions, the moderation
-- trace, the resolution trace, the answered marks, the extensions and decisions never change.
CREATE TRIGGER post_version_is_immutable
    BEFORE UPDATE OR DELETE ON post_version
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER post_version_is_kept
    BEFORE TRUNCATE ON post_version
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER post_moderation_is_immutable
    BEFORE UPDATE OR DELETE ON post_moderation
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER post_moderation_is_kept
    BEFORE TRUNCATE ON post_moderation
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER discussion_resolution_is_immutable
    BEFORE UPDATE OR DELETE ON discussion_resolution
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER discussion_resolution_is_kept
    BEFORE TRUNCATE ON discussion_resolution
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER post_addressed_is_immutable
    BEFORE UPDATE OR DELETE ON post_addressed
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER post_addressed_is_kept
    BEFORE TRUNCATE ON post_addressed
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER review_extension_is_immutable
    BEFORE UPDATE OR DELETE ON review_extension
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER review_extension_is_kept
    BEFORE TRUNCATE ON review_extension
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER decision_is_immutable
    BEFORE UPDATE OR DELETE ON decision
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER decision_is_kept
    BEFORE TRUNCATE ON decision
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER post_is_kept
    BEFORE DELETE ON post
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER post_is_kept_all
    BEFORE TRUNCATE ON post
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

CREATE TRIGGER discussion_is_kept
    BEFORE DELETE ON discussion
    FOR EACH ROW EXECUTE FUNCTION refuse_history_change();
CREATE TRIGGER discussion_is_kept_all
    BEFORE TRUNCATE ON discussion
    FOR EACH STATEMENT EXECUTE FUNCTION refuse_history_change();

-- A post's place, kind and author never change, and its words change only together with a new version that is kept
-- first.
CREATE FUNCTION refuse_lost_post_text() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.discussion_id IS DISTINCT FROM OLD.discussion_id OR NEW.seq IS DISTINCT FROM OLD.seq
        OR NEW.author_id IS DISTINCT FROM OLD.author_id OR NEW.kind IS DISTINCT FROM OLD.kind
        OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'the place, kind and author of a post never change'
            USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.version < OLD.version
        OR (NEW.body IS DISTINCT FROM OLD.body AND NEW.version <> OLD.version + 1)
        OR (NEW.body IS NOT DISTINCT FROM OLD.body AND NEW.version <> OLD.version) THEN
        RAISE EXCEPTION 'the words of a post change only together with a new version'
            USING ERRCODE = 'restrict_violation';
    END IF;
    IF NEW.body IS DISTINCT FROM OLD.body AND NOT EXISTS (
        SELECT 1 FROM post_version WHERE post_id = NEW.id AND version = NEW.version AND body = NEW.body) THEN
        RAISE EXCEPTION 'a new wording of a post is kept as a version first'
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER post_text_is_kept
    BEFORE UPDATE ON post
    FOR EACH ROW EXECUTE FUNCTION refuse_lost_post_text();

-- The copy of a quoted post is kept as it was written.
CREATE TRIGGER post_quote_is_immutable
    BEFORE UPDATE OF quoted_seq, quoted_version, quoted_excerpt ON post
    FOR EACH ROW
    WHEN (OLD.quoted_seq IS DISTINCT FROM NEW.quoted_seq OR OLD.quoted_version IS DISTINCT FROM NEW.quoted_version
        OR OLD.quoted_excerpt IS DISTINCT FROM NEW.quoted_excerpt)
    EXECUTE FUNCTION refuse_history_change();

-- What a reply answers is kept as it was written.
CREATE TRIGGER post_reply_is_immutable
    BEFORE UPDATE OF reply_to, reply_version ON post
    FOR EACH ROW
    WHEN (OLD.reply_to IS DISTINCT FROM NEW.reply_to OR OLD.reply_version IS DISTINCT FROM NEW.reply_version)
    EXECUTE FUNCTION refuse_history_change();

-- The wording a post had at a moment: the newest one written at or before it. The first wording is written with the
-- post, so every moment after the post was written has one.
CREATE FUNCTION post_version_at(answered uuid, moment timestamptz) RETURNS integer
    LANGUAGE sql STABLE AS
$$
SELECT coalesce(max(v.version), 1) FROM post_version v WHERE v.post_id = answered AND v.at <= moment;
$$;

-- A read marker never moves back.
CREATE FUNCTION refuse_unread() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    IF NEW.last_seq < OLD.last_seq THEN
        RAISE EXCEPTION 'a read marker never moves back'
            USING ERRCODE = 'restrict_violation';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER discussion_read_only_grows
    BEFORE UPDATE ON discussion_read
    FOR EACH ROW EXECUTE FUNCTION refuse_unread();

-- Every proposal has its discussion from the moment it is created, in the same transaction: a trigger opens it, so
-- no way of creating a proposal can leave one without. The discussion is opened by the proposal's creator; whether
-- that was a person or an agent, and with which token, is known once the first trail entry, which records the
-- creation, is written, and is taken from there.
CREATE FUNCTION open_proposal_discussion() RETURNS trigger
    LANGUAGE plpgsql AS
$$
DECLARE
    taken integer;
BEGIN
    INSERT INTO discussion_numbering (project_id, next_number) VALUES (NEW.project_id, 2)
        ON CONFLICT (project_id) DO UPDATE SET next_number = discussion_numbering.next_number + 1
        RETURNING next_number - 1 INTO taken;
    INSERT INTO discussion (id, project_id, number, kind, proposal_id, created_at, created_by, actor_kind)
        VALUES (gen_random_uuid(), NEW.project_id, taken, 'proposal', NEW.id, NEW.created_at, NEW.created_by,
                'person');
    RETURN NEW;
END;
$$;

CREATE TRIGGER proposal_opens_discussion
    AFTER INSERT ON proposal
    FOR EACH ROW EXECUTE FUNCTION open_proposal_discussion();

CREATE FUNCTION record_discussion_opener() RETURNS trigger
    LANGUAGE plpgsql AS
$$
BEGIN
    UPDATE discussion SET actor_kind = NEW.actor_kind, agent = NEW.agent, agent_token = NEW.agent_token
        WHERE proposal_id = NEW.proposal_id AND kind = 'proposal';
    RETURN NEW;
END;
$$;

CREATE TRIGGER creation_names_discussion_opener
    AFTER INSERT ON trail_entry
    FOR EACH ROW WHEN (NEW.seq = 1) EXECUTE FUNCTION record_discussion_opener();

-- =====================================================================================================================
-- Search and saved views
-- =====================================================================================================================

-- proposal_search holds one row per proposal, written in the same transaction as every change to the proposal, so
-- a search never shows a text, a state or an author the proposal no longer has. The document weighs the title
-- highest, then the group and the header fields, then the text of the sections. The 'simple' configuration keeps
-- every word as written: proposals mix languages and code, which stemming would mangle. Titles are also searched by
-- trigram.
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE proposal_search (
    proposal_id uuid        PRIMARY KEY REFERENCES proposal (id),
    project_id  uuid        NOT NULL REFERENCES project (id),
    number      integer     NOT NULL CHECK (number >= 1),
    title       text        NOT NULL,
    state       text        NOT NULL,
    group_key   text,
    fields      jsonb       NOT NULL,
    lead        text        NOT NULL,
    body        text        NOT NULL,
    authors     uuid[]      NOT NULL,
    activity_at timestamptz NOT NULL,
    decided_at  timestamptz,
    document    tsvector    NOT NULL,
    UNIQUE (project_id, number)
);

CREATE INDEX proposal_search_document ON proposal_search USING gin (document);
CREATE INDEX proposal_search_title_trigram ON proposal_search USING gin (lower(title) gin_trgm_ops);
CREATE INDEX proposal_search_recent ON proposal_search (project_id, activity_at DESC, number DESC);
CREATE INDEX proposal_search_decided ON proposal_search (project_id, decided_at DESC, number DESC);
CREATE INDEX proposal_search_number_text ON proposal_search (project_id, (number::text) text_pattern_ops);
CREATE INDEX proposal_search_state ON proposal_search (project_id, state);
CREATE INDEX proposal_search_authors ON proposal_search USING gin (authors);

-- A saved view is a named search of one person in one project. Its number counts per person and project and is
-- never given twice, so a link or an agent naming view 3 never reaches a view created after view 3 was deleted.
CREATE TABLE saved_view_counter (
    project_id  uuid    NOT NULL REFERENCES project (id),
    person_id   uuid    NOT NULL,
    last_number integer NOT NULL CHECK (last_number >= 0),
    PRIMARY KEY (project_id, person_id)
);

CREATE TABLE saved_view (
    project_id uuid        NOT NULL REFERENCES project (id),
    person_id  uuid        NOT NULL,
    number     integer     NOT NULL CHECK (number >= 1),
    name       text        NOT NULL CHECK (char_length(name) BETWEEN 1 AND 60),
    query      text        NOT NULL CHECK (char_length(query) <= 500),
    position   integer     NOT NULL CHECK (position >= 0),
    version    bigint      NOT NULL DEFAULT 1 CHECK (version >= 1),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    PRIMARY KEY (project_id, person_id, number)
);

CREATE UNIQUE INDEX saved_view_name ON saved_view (project_id, person_id, lower(name));

-- =====================================================================================================================
-- Notifications
-- =====================================================================================================================

-- What a person watches: a whole project (number 0), one proposal or one discussion. The most specific row decides:
-- a discussion row over a proposal row over a project row. Level 'none' mutes the item; deleting the row unwatches it.
CREATE TABLE notification_subscription (
    person_id  uuid        NOT NULL,
    project_id uuid        NOT NULL REFERENCES project (id),
    target     text        NOT NULL CHECK (target IN ('project', 'proposal', 'discussion')),
    number     integer     NOT NULL CHECK (number >= 0),
    level      text        NOT NULL CHECK (level IN ('all', 'important', 'none')),
    -- Why the row exists: chosen by the person, or watched for them because they wrote, posted in, were mentioned
    -- in, decided or took a position on the item, or because they created, decide or write in the project. A chosen
    -- row is never overwritten by an automatic one.
    origin     text        NOT NULL,
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    PRIMARY KEY (person_id, project_id, target, number),
    CHECK ((target = 'project') = (number = 0)),
    CONSTRAINT notification_subscription_origin_check
        CHECK (origin IN ('chosen', 'authored', 'posted', 'mentioned', 'decided', 'positioned', 'member'))
);

CREATE INDEX notification_subscription_item ON notification_subscription (project_id, target, number);

-- The authors of a proposal watch it from the moment they become authors, whichever way they were added.
CREATE FUNCTION notification_watch_authored() RETURNS trigger AS $$
BEGIN
    INSERT INTO notification_subscription (person_id, project_id, target, number, level, origin, created_at,
                                           updated_at)
    SELECT NEW.person_id, p.project_id, 'proposal', p.number, 'all', 'authored', NEW.added_at, NEW.added_at
    FROM proposal p WHERE p.id = NEW.proposal_id
    ON CONFLICT DO NOTHING;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER notification_watch_authored AFTER INSERT ON proposal_author
    FOR EACH ROW EXECUTE FUNCTION notification_watch_authored();

-- An inbox entry. Every kind of news keeps an entry of its own per person: posts of a discussion fold into its slot
-- 'posts' while it is unread, each news without a post (an ask, a decline, a move, an answer, a version) has a slot of
-- its own per discussion, and a decision, a position and a newcomer get one each ('decided:<outcome>',
-- 'position:<person>', 'joined:<person>'). A membership and a newcomer name no discussion, so their entries alone have
-- discussion 0 and no posts.
CREATE TABLE notification_entry (
    id             uuid        PRIMARY KEY,
    person_id      uuid        NOT NULL,
    project_id     uuid        NOT NULL REFERENCES project (id),
    discussion     integer     NOT NULL,
    proposal       integer     CHECK (proposal >= 1),
    -- The strongest reason folded in since the entry was last read: a decision over a mention over activity.
    reason         text        NOT NULL,
    -- New posts since the entry was last read; a mention in a post already counted adds none.
    posts          integer     NOT NULL CHECK (posts >= 0),
    -- The first post the person has not seen, which the entry links to, and the newest one.
    first_post     integer     NOT NULL,
    last_post      integer     NOT NULL,
    last_actor     uuid        NOT NULL,
    last_agent     text,
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL,
    read_at        timestamptz,
    -- Waiting for the person's daily digest mail.
    digest_pending boolean     NOT NULL DEFAULT false,
    -- Set when a person marks an entry unread again: the next event starts the count anew instead of adding to posts
    -- already read.
    count_restart  boolean     NOT NULL DEFAULT false,
    slot           text        NOT NULL DEFAULT 'posts',
    -- What the newest news without a post says: the states of an ask, a decline or a move, its reason or note, and the
    -- version an answer names; for a membership or a newcomer, the role in to_state.
    from_state     text,
    to_state       text,
    note           text,
    version        integer     CHECK (version >= 1),
    -- The post that gave an entry about posts its reason: the mention, the quote or the concern the inbox names, so
    -- "mentioned you" never shows the words of a weaker post written after the mention.
    reason_post    integer,
    CONSTRAINT notification_entry_reason_check
        CHECK (reason IN ('activity', 'concern', 'quote', 'mention', 'declined', 'request', 'decision', 'moved',
                          'granted', 'answered', 'member', 'position', 'joined', 'version')),
    CONSTRAINT notification_entry_slot_check
        CHECK (slot IN ('posts', 'request', 'declined', 'moved', 'answered', 'member', 'version')
               OR slot LIKE 'decided:%' OR slot LIKE 'joined:%' OR slot LIKE 'position:%'),
    CONSTRAINT notification_entry_slot_key UNIQUE (person_id, project_id, discussion, slot),
    CONSTRAINT notification_entry_place_check
        CHECK (CASE WHEN slot = 'member' OR slot LIKE 'joined:%'
                    THEN discussion = 0 AND first_post = 0 AND last_post = 0
                    ELSE discussion >= 1 AND first_post >= 1 AND last_post >= 1 END)
);

CREATE INDEX notification_entry_inbox ON notification_entry (person_id, updated_at DESC, id DESC);
CREATE INDEX notification_entry_unread ON notification_entry (person_id) WHERE read_at IS NULL;
CREATE INDEX notification_entry_digest ON notification_entry (person_id) WHERE digest_pending;
-- Read entries are deleted after a while.
CREATE INDEX notification_entry_read ON notification_entry (read_at) WHERE read_at IS NOT NULL;

-- Which posts were already counted for a person, so an event delivered twice, or two events about one post (a post
-- and the mention in it), count the post once.
CREATE TABLE notification_counted (
    person_id  uuid    NOT NULL,
    project_id uuid    NOT NULL REFERENCES project (id),
    discussion integer NOT NULL,
    post       integer NOT NULL,
    PRIMARY KEY (person_id, project_id, discussion, post)
);

-- How a person wants mail about notifications; no row means immediate mail with the person's default language.
CREATE TABLE notification_settings (
    person_id             uuid        PRIMARY KEY,
    email                 text        NOT NULL CHECK (email IN ('immediate', 'daily', 'off')),
    -- With a daily digest, mentions and decisions still come at once.
    important_immediately boolean     NOT NULL,
    language              text        NOT NULL CHECK (language ~ '^[a-z]{2,3}$'),
    updated_at            timestamptz NOT NULL
);

-- One digest per person and day, written in the transaction that puts the digest mail into the outbox: a second
-- run, a retry after a crash or a second server finds the row and sends nothing.
CREATE TABLE notification_digest (
    person_id  uuid        NOT NULL,
    day        date        NOT NULL,
    mail_id    uuid        NOT NULL,
    entries    integer     NOT NULL CHECK (entries >= 1),
    created_at timestamptz NOT NULL,
    PRIMARY KEY (person_id, day)
);

-- A person whose daily digest failed: after a few failures in a row it is given up and logged once.
CREATE TABLE notification_digest_failure (
    person_id uuid        PRIMARY KEY,
    attempts  integer     NOT NULL CHECK (attempts >= 1),
    failed_at timestamptz NOT NULL
);

-- A person's secret feed key, stored only as its SHA-256; regenerating replaces it, revoking deletes it.
CREATE TABLE notification_feed_key (
    person_id  uuid        PRIMARY KEY,
    key_hash   bytea       NOT NULL UNIQUE,
    created_at timestamptz NOT NULL
);

-- One event, written in the transaction of the change that raised it, so it exists exactly when the change does. A
-- worker expands it into one delivery per person and then leaves it to the deliveries; the row is deleted once the
-- last of them is done.
CREATE TABLE notification_event (
    id            bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    kind          text        NOT NULL,
    project       text        NOT NULL,
    discussion    integer     NOT NULL CHECK (discussion >= 1),
    proposal      integer     CHECK (proposal >= 1),
    post          integer     NOT NULL CHECK (post >= 1),
    actor         uuid        NOT NULL,
    actor_kind    text        NOT NULL CHECK (actor_kind IN ('PERSON', 'AGENT')),
    agent         text,
    happened_at   timestamptz NOT NULL,
    -- What only some kinds carry: the post's id and the post it answers (post), the name and person mentioned
    -- (mention), whether a concern was overruled and in which revision (resolved), the states (decision, ask, move).
    post_id       uuid,
    reply_to      integer,
    username      text,
    mentioned     uuid,
    overruled     boolean,
    revision      integer,
    state_from    text,
    state_to      text,
    -- Whether the deliveries were written; until then the worker tries again with a growing pause.
    expanded      boolean     NOT NULL DEFAULT false,
    attempts      integer     NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_try_at   timestamptz NOT NULL,
    -- The kind of the last failure, never a person's data.
    last_error    text,
    -- The reason or note of a move or an answer, the people a move addresses (authors and those who act next) and the
    -- people whose ask it granted.
    note          text,
    told          uuid[],
    granted       uuid[],
    CONSTRAINT notification_event_kind_check
        CHECK (kind IN ('post', 'mention', 'quote', 'concern', 'resolved', 'decision', 'ask', 'ask-declined', 'moved',
                        'answered', 'position', 'version'))
);

CREATE INDEX notification_event_due ON notification_event (next_try_at, id) WHERE NOT expanded;

-- One event still to be told to one person. Delivering it folds the inbox entry, writes the mail and deletes this row
-- in one transaction, so it happens exactly once; a failure moves next_try_at on and leaves the other people alone.
CREATE TABLE notification_delivery (
    event_id    bigint      NOT NULL REFERENCES notification_event (id) ON DELETE CASCADE,
    person_id   uuid        NOT NULL,
    attempts    integer     NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_try_at timestamptz NOT NULL,
    last_error  text,
    PRIMARY KEY (event_id, person_id)
);

CREATE INDEX notification_delivery_due ON notification_delivery (next_try_at, event_id, person_id);

-- What a notification mail is about, written with the mail: the outbox asks before sending whether the person may
-- still read it, at the same address. One row per discussion of the mail; a digest has one per entry.
CREATE TABLE notification_mail_guard (
    mail_id    uuid    NOT NULL REFERENCES mail_outbox (id) ON DELETE CASCADE,
    person_id  uuid    NOT NULL,
    -- No reference: a mail of a project deleted meanwhile must find its guard rows and be cancelled.
    project_id uuid    NOT NULL,
    discussion integer NOT NULL,
    -- The post whose text the mail quotes; empty for a digest, which names titles only.
    post       integer,
    address    text    NOT NULL,
    -- For a mail about one event: the event and the person, so a second delivery never writes a second mail.
    dedupe     text    UNIQUE,
    -- The line of a daily digest the row stands for, counted from 0, so the send-time check can drop the lines its
    -- reader may no longer see and send the rest. Empty for mails about one event.
    ordinal    integer CHECK (ordinal IS NULL OR ordinal >= 0),
    PRIMARY KEY (mail_id, project_id, discussion)
);
