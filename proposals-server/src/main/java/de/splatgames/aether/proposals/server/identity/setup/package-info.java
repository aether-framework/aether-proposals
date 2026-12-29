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
 * The first run of an instance and its own settings.
 *
 * <p>{@link de.splatgames.aether.proposals.server.identity.setup.Setup} creates the first administrator while the
 * instance has no account; {@link de.splatgames.aether.proposals.server.identity.setup.InstanceSettings} keeps the
 * settings an administrator changes at run time, such as the public address, and the locks that let one
 * check-then-change run alone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity.setup;
