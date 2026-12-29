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
 * Sign-in through external providers that an administrator sets up in the database: any OpenID Connect provider
 * (GitLab, Gitea, Forgejo, Codeberg, Keycloak ...) and GitHub.
 *
 * <h2>Identities</h2>
 * An account's identity at a provider is the provider's issuer and the subject it gives the person. An identity is
 * connected to an account only by the person signed in to that account, or when the account is created through the
 * provider. An e-mail address never connects anything: a provider's verified address that an account has already is
 * refused with a hint to sign in and connect the provider in the account settings.
 *
 * <h2>Secrets</h2>
 * Client secrets are sealed with the server's secret key before they are stored, and never answered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.proposals.server.identity.provider;
