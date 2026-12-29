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

/**
 * Mail: a stored outbox that sends every mail at least once and loses none.
 *
 * <p>Other features call {@link de.splatgames.aether.proposals.server.platform.mail.MailOutbox#enqueue(Mail)} inside
 * the transaction of what causes the mail; the mail is then stored in {@code mail_outbox} with it, its values
 * encrypted, and the {@link de.splatgames.aether.proposals.server.platform.mail.OutboxRunner} hands it to the mail
 * server after the commit, with retries and backoff, marking it sent or failed. Recipients choose per address
 * whether notifications come at once or in a digest
 * ({@link de.splatgames.aether.proposals.server.platform.mail.MailPreferences}).
 *
 * <p>Below: {@code template} writes mails from the text files {@code mail/<language>.properties}, {@code delivery}
 * stores, claims and sends them, {@code digest} gathers notifications into digests. The mail server is set by Spring's
 * {@code spring.mail.*}, the outbox by {@link de.splatgames.aether.proposals.server.platform.mail.MailSettings}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.proposals.server.platform.mail.MailOutbox
 */
package de.splatgames.aether.proposals.server.platform.mail;
