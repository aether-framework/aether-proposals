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


package de.splatgames.aether.proposals.server.search.query;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A search query that cannot be run as written: an unknown key, a value of the wrong form, or a query too long.
 *
 * <p>The message says what to change in words a person can act on; {@link #key()} names the offending key, if a key
 * is at fault, and {@link #start()} and {@link #end()} mark the offending part of the query.
 *
 * <p>Instances are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QueryException extends RuntimeException {

    /**
     * The serial form's version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * What is wrong.
     */
    @NotNull
    private final Reason reason;

    /**
     * The key at fault, or {@code null} if no key is.
     */
    @Nullable
    private final String key;

    /**
     * Where the offending part starts, in UTF-16 units from 0.
     */
    private final int start;

    /**
     * Where it ends, exclusive.
     */
    private final int end;

    /**
     * Creates the exception for a value of the wrong form.
     *
     * @param message what to change
     * @param key     the key at fault, or {@code null} if no key is
     * @param start   where the offending part starts
     * @param end     where it ends, exclusive
     * @throws NullPointerException if {@code message} is {@code null}
     */
    public QueryException(@NotNull final String message, @Nullable final String key, final int start, final int end) {
        this(message, Reason.BAD_VALUE, key, start, end);
    }

    /**
     * Creates the exception.
     *
     * @param message what to change
     * @param reason  what is wrong
     * @param key     the key at fault, or {@code null} if no key is
     * @param start   where the offending part starts
     * @param end     where it ends, exclusive
     * @throws NullPointerException if {@code message} or {@code reason} is {@code null}
     */
    public QueryException(@NotNull final String message,
                          @NotNull final Reason reason,
                          @Nullable final String key,
                          final int start,
                          final int end) {
        super(Objects.requireNonNull(message, "message"));
        this.reason = Objects.requireNonNull(reason, "reason");
        this.key = key;
        this.start = start;
        this.end = end;
    }

    /**
     * Returns what is wrong.
     *
     * @return the reason
     */
    @NotNull
    public Reason reason() {
        return this.reason;
    }

    /**
     * Returns the key at fault.
     *
     * @return the key in lower case, or {@code null} if no key is at fault
     */
    @Nullable
    public String key() {
        return this.key;
    }

    /**
     * Returns where the offending part starts.
     *
     * @return the offset in UTF-16 units from 0
     */
    public int start() {
        return this.start;
    }

    /**
     * Returns where the offending part ends.
     *
     * @return the offset in UTF-16 units, exclusive
     */
    public int end() {
        return this.end;
    }

    /**
     * What is wrong with a query, for a client that words the fault in the reader's language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {

        /**
         * A key that is neither a filter every project knows nor a header field of the template.
         */
        UNKNOWN_KEY("unknown-key"),

        /**
         * A known key without a value, or with one of the wrong form or one the project does not know.
         */
        BAD_VALUE("bad-value"),

        /**
         * The query is longer than allowed.
         */
        TOO_LONG("too-long"),

        /**
         * The query has more parts than allowed.
         */
        TOO_MANY("too-many");

        /**
         * The name clients see.
         */
        @NotNull
        private final String code;

        /**
         * Creates a constant.
         *
         * @param code the name clients see
         */
        Reason(@NotNull final String code) {
            this.code = code;
        }

        /**
         * Returns the name clients see.
         *
         * @return for example {@code unknown-key}
         */
        @NotNull
        public String code() {
            return this.code;
        }
    }
}
