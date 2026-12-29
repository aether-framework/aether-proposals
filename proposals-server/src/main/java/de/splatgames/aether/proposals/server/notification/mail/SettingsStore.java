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

package de.splatgames.aether.proposals.server.notification.mail;

import de.splatgames.aether.proposals.server.person.PersonId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Stores what each person chose for mail about notifications.
 *
 * <p>Thread-safe; every method is one statement in the caller's transaction, if there is one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class SettingsStore {

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient database;

    /**
     * Creates the store.
     *
     * @param database the database
     * @throws NullPointerException if {@code database} is {@code null}
     */
    public SettingsStore(@NotNull final JdbcClient database) {
        this.database = Objects.requireNonNull(database, "database");
    }

    /**
     * Returns what a person chose.
     *
     * @param person the person
     * @return the settings, {@link NotificationSettings#DEFAULT} if the person never chose
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public NotificationSettings of(@NotNull final PersonId person) {
        return this.chosen(person).orElse(NotificationSettings.DEFAULT);
    }

    /**
     * Returns the settings a person chose, if the person ever chose any.
     *
     * @param person the person
     * @return the settings, empty if the person never chose
     * @throws NullPointerException if {@code person} is {@code null}
     */
    @NotNull
    public Optional<NotificationSettings> chosen(@NotNull final PersonId person) {
        return this.database.sql("SELECT email, important_immediately, language FROM notification_settings "
                        + "WHERE person_id = ?")
                .param(person.value())
                .query((row, index) -> new NotificationSettings(EmailMode.fromCode(row.getString("email")),
                        row.getBoolean("important_immediately"), row.getString("language")))
                .optional();
    }

    /**
     * Returns the language a person's mails are written in: the one the person chose, or the fallback if the person
     * never chose.
     *
     * @param person   the person
     * @param fallback the language for a person who never chose, such as the one the person's browser asks for
     * @return the language
     * @throws NullPointerException if {@code person} or {@code fallback} is {@code null}
     */
    @NotNull
    public Locale languageOf(@NotNull final PersonId person, @NotNull final Locale fallback) {
        Objects.requireNonNull(fallback, "fallback");
        return this.chosen(Objects.requireNonNull(person, "person"))
                .map(settings -> Locale.of(settings.language())).orElse(fallback);
    }

    /**
     * Returns what each of several people chose, in one query; who never chose gets the default.
     *
     * @param people the people
     * @return their settings, one for each of {@code people}
     * @throws NullPointerException if {@code people} is or holds {@code null}
     */
    @NotNull
    public Map<PersonId, NotificationSettings> ofAll(@NotNull final Collection<PersonId> people) {
        final Map<PersonId, NotificationSettings> chosen = new HashMap<>();
        for (final PersonId person : people) {
            chosen.put(Objects.requireNonNull(person, "person"), NotificationSettings.DEFAULT);
        }
        if (chosen.isEmpty()) {
            return chosen;
        }
        this.database.sql("SELECT person_id, email, important_immediately, language FROM notification_settings "
                        + "WHERE person_id = ANY(?::uuid[])")
                .param(chosen.keySet().stream().map(person -> person.value().toString()).toArray(String[]::new))
                .query((row, index) -> Map.entry(PersonId.of(row.getObject("person_id", UUID.class)),
                        new NotificationSettings(EmailMode.fromCode(row.getString("email")),
                                row.getBoolean("important_immediately"), row.getString("language"))))
                .list().forEach(entry -> chosen.put(entry.getKey(), entry.getValue()));
        return chosen;
    }

    /**
     * Stores what a person chose, replacing an earlier choice.
     *
     * @param person   the person
     * @param settings the settings
     * @param at       when
     * @throws NullPointerException if an argument is {@code null}
     */
    public void save(@NotNull final PersonId person, @NotNull final NotificationSettings settings,
                     @NotNull final Instant at) {
        this.database.sql("INSERT INTO notification_settings (person_id, email, important_immediately, language, "
                        + "updated_at) VALUES (?, ?, ?, ?, ?) ON CONFLICT (person_id) DO UPDATE SET "
                        + "email = EXCLUDED.email, important_immediately = EXCLUDED.important_immediately, "
                        + "language = EXCLUDED.language, updated_at = EXCLUDED.updated_at")
                .params(person.value(), settings.email().code(), settings.importantImmediately(), settings.language(),
                        Timestamp.from(Objects.requireNonNull(at, "at")))
                .update();
    }

    /**
     * Turns mail about notifications off for a person and keeps the rest of the person's choice.
     *
     * @param person the person
     * @param at     when
     * @throws NullPointerException if an argument is {@code null}
     */
    public void turnOff(@NotNull final PersonId person, @NotNull final Instant at) {
        final NotificationSettings now = this.of(person);
        this.save(person, new NotificationSettings(EmailMode.OFF, now.importantImmediately(), now.language()), at);
    }
}
