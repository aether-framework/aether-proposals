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
 * Changing the e-mail address of one's own account: the new address is used only after the link sent to it is opened
 * by the same person.
 *
 * <p>{@link de.splatgames.aether.proposals.server.identity.account.emailchange.EmailChanges} keeps at most one pending
 * change per account and stores only the hash of its link's token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity.account.emailchange;
