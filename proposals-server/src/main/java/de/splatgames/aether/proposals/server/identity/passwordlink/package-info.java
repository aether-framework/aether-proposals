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
 * Links that set a password: the reset link somebody asks for by mail, and the one-time link an account an
 * administrator created gets, to sign in once and set its first way to sign in.
 *
 * <p>Both are single-use and expire; only a hash of their token is stored. Asking for a reset answers the same for
 * every address, and the work that differs (finding the account, storing the link, the mail) runs after the answer, so
 * neither the answer nor its timing tells which addresses have accounts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity.passwordlink;
