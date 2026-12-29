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


package de.splatgames.aether.proposals.server.platform.web;

import java.io.IOException;
import java.io.Serial;

/**
 * Thrown while a request body is read, once it grows past {@link BodyLimitFilter#LIMIT}. Reading stops there, so a
 * large body never fills the memory; {@link ApiProblemHandler} answers with {@link ProblemType#BODY_TOO_LARGE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BodyTooLargeException extends IOException {

    /**
     * The version of the serialized form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param limit the most bytes a body may have
     */
    public BodyTooLargeException(final long limit) {
        super("The request body is larger than " + limit + " bytes");
    }
}
