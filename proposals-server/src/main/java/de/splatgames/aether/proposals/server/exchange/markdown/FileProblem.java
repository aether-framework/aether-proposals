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


package de.splatgames.aether.proposals.server.exchange.markdown;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Why a file cannot be read: a sentence that says what is wrong and how to fix it, and the line it concerns.
 *
 * <p>Thrown while a file is decoded or read; {@link ProposalFileReader} turns it into a {@link ReadResult.Refused}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FileProblem extends RuntimeException {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The line, counted from 1; 0 for the file as a whole.
     */
    private final int line;

    /**
     * Creates a problem.
     *
     * @param line   the line, counted from 1, or 0 for the whole file
     * @param reason what is wrong and how to fix it
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    public FileProblem(final int line, @NotNull final String reason) {
        super(Objects.requireNonNull(reason, "reason"), null, false, false);
        this.line = line;
    }

    /**
     * Returns the line.
     *
     * @return the line, counted from 1, or 0 for the whole file
     */
    public int line() {
        return this.line;
    }
}
