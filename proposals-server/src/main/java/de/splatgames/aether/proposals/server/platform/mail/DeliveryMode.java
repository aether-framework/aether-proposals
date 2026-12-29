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

/**
 * How a recipient wants {@linkplain MailCategory#NOTIFICATION notification mails}: one by one at once, or gathered
 * into a digest. Kept per recipient by {@link MailPreferences}; a recipient who chose nothing gets {@link #IMMEDIATE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MailPreferences
 */
public enum DeliveryMode {

    /**
     * Every notification is a mail of its own, sent right after the transaction that caused it.
     */
    IMMEDIATE,

    /**
     * Notifications wait and go out together in one digest mail, once the oldest of them is older than the digest
     * interval ({@code proposals.mail.digest-interval}).
     */
    DIGEST
}
