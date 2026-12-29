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


package de.splatgames.aether.proposals.server.project.access;

/**
 * What a person wants to do in a project, as asked of {@link ProposalPermissions}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ProposalAction {

    /**
     * Read the project, its template and its proposals with their versions, positions and trail.
     */
    READ,

    /**
     * Start a new proposal.
     */
    CREATE_PROPOSAL,

    /**
     * Edit a draft or publish a version, as one of the proposal's authors or the owner.
     */
    EDIT_PROPOSAL,

    /**
     * Ask for a state change; the template's transition decides which roles may make it.
     */
    CHANGE_STATE,

    /**
     * Take, change or withdraw a position on a version.
     */
    TAKE_POSITION,

    /**
     * Change the project's settings, deciders or template, as its owner.
     */
    CONFIGURE
}
