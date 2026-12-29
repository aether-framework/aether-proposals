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
 * Says whether a mail must go out at once or follows what its recipient chose.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DeliveryMode
 */
public enum MailCategory {

    /**
     * A mail somebody waits for, such as the link that confirms an address. It always goes out at once, whatever
     * {@link DeliveryMode} the recipient chose.
     */
    TRANSACTIONAL,

    /**
     * A mail that tells about something that happened. It goes out at once or waits for the recipient's digest, as the
     * recipient's {@link DeliveryMode} says. Transactional mails are sent before notifications when both are due.
     */
    NOTIFICATION
}
