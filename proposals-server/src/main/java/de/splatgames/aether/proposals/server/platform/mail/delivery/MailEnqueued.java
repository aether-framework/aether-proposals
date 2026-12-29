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

package de.splatgames.aether.proposals.server.platform.mail.delivery;

/**
 * Tells the background delivery that a mail was put into the outbox. It is published inside the transaction that wrote
 * the mail and heard only after that transaction committed, so the delivery never looks for a row that is not there
 * yet, and a rolled-back mail wakes nobody.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record MailEnqueued() {
}
