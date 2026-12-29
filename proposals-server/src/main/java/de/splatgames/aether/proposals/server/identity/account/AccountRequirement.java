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

import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import org.jetbrains.annotations.NotNull;

/**
 * Something a signed-in account must set up before it may do anything else.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum AccountRequirement {

    /**
     * The account has no way to sign in yet: no password, no passkey and no provider. This is so after it signed in
     * once with the link an administrator's new account gets by mail.
     */
    SIGN_IN_METHOD("sign-in-method", ProblemType.SIGN_IN_METHOD_REQUIRED,
            "Set a password or add a passkey first; until then your account can do nothing else"),

    /**
     * The instance requires a second factor of the account (see {@link SecondFactorPolicy}), and it has neither an
     * authenticator app nor a passkey.
     */
    SECOND_FACTOR("second-factor", ProblemType.SECOND_FACTOR_REQUIRED,
            "This instance requires a second factor; set up an authenticator app or add a passkey first");

    /**
     * The name in the API.
     */
    @NotNull
    private final String code;

    /**
     * The problem type of a refused request.
     */
    @NotNull
    private final ProblemType problem;

    /**
     * What the person has to do, for the refusal.
     */
    @NotNull
    private final String advice;

    /**
     * Creates a constant.
     *
     * @param code    the name in the API
     * @param problem the problem type of a refused request
     * @param advice  what the person has to do
     */
    AccountRequirement(@NotNull final String code, @NotNull final ProblemType problem, @NotNull final String advice) {
        this.code = code;
        this.problem = problem;
        this.advice = advice;
    }

    /**
     * Returns the name in the API.
     *
     * @return the name, such as {@code second-factor}
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * Returns the problem type of a request this requirement refuses.
     *
     * @return the problem type
     */
    @NotNull
    public ProblemType problem() {
        return this.problem;
    }

    /**
     * Returns what the person has to do.
     *
     * @return the advice, one sentence
     */
    @NotNull
    public String advice() {
        return this.advice;
    }
}
