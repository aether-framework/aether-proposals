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


package de.splatgames.aether.proposals.server.exchange;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * What an import did, or would do, with one file of the archive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum FileOutcome {

    /**
     * The file made a new proposal, with its text as version 1 and its state.
     */
    @JsonProperty("created")
    CREATED,

    /**
     * The file changed since the last import and the proposal did not: its text became a new version, its state the
     * proposal's state, or both.
     */
    @JsonProperty("revised")
    REVISED,

    /**
     * The file says exactly what the proposal says; nothing changed.
     */
    @JsonProperty("unchanged")
    UNCHANGED,

    /**
     * The proposal changed on the server since the last import and the file did not: the file is older and the
     * proposal stays as it is. Export the project to bring the file up to date.
     */
    @JsonProperty("kept")
    KEPT,

    /**
     * The proposal and the file both changed since the last import, or the proposal was never imported and says
     * something else: neither is overwritten.
     */
    @JsonProperty("conflict")
    CONFLICT,

    /**
     * The file cannot be read into a proposal; the reason says why and where.
     */
    @JsonProperty("refused")
    REFUSED,

    /**
     * The index file or a companion file, kept as uploaded for later exports.
     */
    @JsonProperty("stored")
    STORED,

    /**
     * A file the import does not read: in a folder, or not named like a proposal file, the index or a companion.
     */
    @JsonProperty("ignored")
    IGNORED
}
