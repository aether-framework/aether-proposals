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

package de.splatgames.aether.proposals.server.identity.account;

/**
 * The role of an account on the instance. Roles in projects are separate and do not depend on it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum InstanceRole {

    /**
     * Runs the instance: sets up sign-in providers, registration and the public address, reads the security log and
     * changes other accounts' roles and states. An instance always keeps at least one active administrator.
     */
    ADMINISTRATOR,

    /**
     * A person with an account and no rights on the instance itself.
     */
    MEMBER
}
