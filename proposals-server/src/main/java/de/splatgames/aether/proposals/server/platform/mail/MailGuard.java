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

package de.splatgames.aether.proposals.server.platform.mail;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Checks a waiting mail once more right before the outbox sends it, so a mail whose reason went away while it waited
 * is never sent: a notification about a project its recipient may no longer read, about a post a moderator hid since,
 * or to an address the account no longer has.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The outbox asks before every try, also before a retry. An empty answer sends the mail; a reason cancels it
 *       for good: the mail is marked {@code CANCELLED} with the reason and its values are deleted.</li>
 *   <li>The guard answers for mails it knows nothing about with an empty answer, so a transactional mail, such as a
 *       sign-in link, is never stopped by it.</li>
 *   <li>A guard that throws does not cancel: the try is given back and made again later.</li>
 *   <li>The reason is stored in {@code mail_outbox.last_error}; it names no address and no person.</li>
 *   <li>A guard that knows how may also send a mail with fewer values than it was written with, through
 *       {@link #verdict(UUID, String, Map)}, such as a digest without an entry its reader may no longer see.</li>
 * </ul>
 *
 * <p>The platform holds no guard itself and sends everything when the application provides none. The application's
 * guard is a Spring bean; there is at most one. Implementations must be thread-safe: the outbox asks from several
 * workers at once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface MailGuard {

    /**
     * Tells why a mail must not be sent any more.
     *
     * @param mail      the id of the mail in the outbox
     * @param recipient the address the mail goes to
     * @return the reason to cancel it, without addresses or names; empty to send it
     */
    @NotNull
    Optional<String> refusal(@NotNull final UUID mail, @NotNull final String recipient);

    /**
     * Decides about a mail: send it, possibly with fewer values, or cancel it. The outbox asks this method; by
     * default it sends the mail unchanged unless {@link #refusal(UUID, String)} gives a reason.
     *
     * @param mail      the id of the mail in the outbox
     * @param recipient the address the mail goes to
     * @param values    the values the mail was written with
     * @return the verdict
     */
    @NotNull
    default MailVerdict verdict(@NotNull final UUID mail, @NotNull final String recipient,
                                @NotNull final Map<String, String> values) {
        return this.refusal(mail, recipient).map(MailVerdict::cancel).orElseGet(() -> MailVerdict.send(values));
    }
}
