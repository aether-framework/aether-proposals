/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.proposals.server.identity.registration;

import org.jetbrains.annotations.NotNull;

/**
 * Sends the mails about accounts that carry a link: registration confirmations, invitations, the note that an address
 * has an account already, the link that sets up a new account's first way to sign in, and password resets.
 *
 * <h2>Contract</h2>
 * {@link #send(ConfirmationMail)} is called inside the transaction that stores the registration or the invitation. An
 * implementation must not lose a mail once that transaction commits, and must not send one whose transaction rolls
 * back: it stores the mail in the same transaction, for delivery after the commit. It throws only if it cannot even
 * store the mail, which rolls the registration back, so the person can try again.
 *
 * <p>The link carries a secret token: an implementation never writes it to a log.
 *
 * <p>{@link #available()} tells whether mails reach anybody; while it is {@code false}, features that only work with
 * mail (self-registration, password resets) are refused instead of storing mails nobody receives.
 *
 * <h2>Usage</h2>
 * {@link OutboxConfirmationMailer} is the server's implementation; tests replace it with one that records.
 * <pre>{@code
 * @Transactional
 * public void invite(final String address, final URI link, final Instant expires) {
 *     storeInvitation(address, link, expires);
 *     mailer.send(new ConfirmationMail(ConfirmationMail.Kind.INVITATION, address, link, expires, Locale.ENGLISH));
 * }
 * }</pre>
 *
 * <h2>Thread safety</h2>
 * Implementations are safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface ConfirmationMailer {

    /**
     * Sends a mail, after the caller's transaction commits.
     *
     * @param mail the mail
     * @throws RuntimeException if the mail cannot be stored for delivery; the caller's transaction then rolls back
     */
    void send(@NotNull final ConfirmationMail mail);

    /**
     * Tells whether mails reach anybody: whether the instance has a mail server.
     *
     * @return {@code true} if mails are sent
     */
    boolean available();
}
