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
 * The people who act in a project, as far as the proposal process needs them: an opaque identifier, and who acts in a
 * request (the person, or an agent on that person's behalf).
 *
 * <p>Accounts, sign-in and profiles live elsewhere; this package only names a person. {@link
 * de.splatgames.aether.proposals.server.person.CurrentActor} is the seam through which the sign-in tells the
 * proposal process who sent a request.
 */
package de.splatgames.aether.proposals.server.person;
