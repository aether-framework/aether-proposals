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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One broken rule in a list of problems: a stable code a client translates, the values its sentence names, and the
 * English sentence for logs, agents and English pages.
 *
 * <p>A refusal that lists several problems sends the sentences as the member {@code "problems"} and, in the same order,
 * the codes with their values as the member {@code "rules"}, so a page in another language says each problem in its
 * own words without reading the English one:
 *
 * <pre>{@code
 * {"status": 422, "problems": ["The state review needs a name of 1 to 120 characters"],
 *  "rules": [{"rule": "name-length", "part": "state", "key": "review", "max": 120}]}
 * }</pre>
 *
 * <pre>{@code
 * final List<RuleBreach> breaches = TemplateValidator.check(template);
 * if (!breaches.isEmpty()) {
 *     throw RuleBreach.refusal(ApiException.invalid(ProblemType.TEMPLATE_INVALID, RuleBreach.joined(breaches)),
 *             breaches);
 * }
 * }</pre>
 *
 * @param rule   the rule's code, lower-case words joined by hyphens, such as {@code name-length}; never changes once
 *               published
 * @param values the values the sentence names, by name, in a stable order; never the name {@code "rule"}
 * @param text   the English sentence
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record RuleBreach(@NotNull String rule, @NotNull @Unmodifiable Map<String, Object> values,
                         @NotNull String text) {

    /**
     * Checks and copies the parts.
     *
     * @param rule   the rule's code
     * @param values the values the sentence names
     * @param text   the English sentence
     * @throws NullPointerException     if a part, a value name or a value is {@code null}
     * @throws IllegalArgumentException if a value is called {@code "rule"}
     */
    public RuleBreach {
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(text, "text");
        if (Objects.requireNonNull(values, "values").containsKey("rule")) {
            throw new IllegalArgumentException("a value cannot be called rule");
        }
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /**
     * Creates a breach whose values are given as name and value in turn.
     *
     * @param rule   the rule's code
     * @param text   the English sentence
     * @param values the values' names and values, alternating: name, value, name, value
     * @return the breach
     * @throws IllegalArgumentException if the names and values do not pair up, a name is no string or a value is
     *                                  called {@code "rule"}
     */
    @NotNull
    public static RuleBreach of(@NotNull final String rule, @NotNull final String text,
                                @NotNull final Object... values) {
        if (values.length % 2 != 0) {
            throw new IllegalArgumentException("the values must pair up as name and value");
        }
        final Map<String, Object> named = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            if (!(values[index] instanceof final String name)) {
                throw new IllegalArgumentException("a value's name must be a string");
            }
            named.put(name, Objects.requireNonNull(values[index + 1], name));
        }
        return new RuleBreach(rule, named, text);
    }

    /**
     * Returns the breach as one entry of the member {@code "rules"}: the code under {@code "rule"}, then the values.
     *
     * @return the entry
     */
    @NotNull
    @Unmodifiable
    public Map<String, Object> asMember() {
        final Map<String, Object> member = new LinkedHashMap<>();
        member.put("rule", this.rule);
        member.putAll(this.values);
        return Collections.unmodifiableMap(member);
    }

    /**
     * Returns the English sentences of breaches, in their order.
     *
     * @param breaches the breaches
     * @return the sentences
     */
    @NotNull
    @Unmodifiable
    public static List<String> texts(@NotNull final List<RuleBreach> breaches) {
        return breaches.stream().map(RuleBreach::text).toList();
    }

    /**
     * Joins the English sentences of breaches into one detail.
     *
     * @param breaches the breaches
     * @return the sentences, separated by semicolons
     */
    @NotNull
    public static String joined(@NotNull final List<RuleBreach> breaches) {
        return String.join("; ", texts(breaches));
    }

    /**
     * Adds breaches to a refusal as the members {@code "problems"} and {@code "rules"}.
     *
     * @param refusal  the refusal
     * @param breaches the breaches, in the order they are listed
     * @return the refusal, for throwing
     */
    @NotNull
    public static ApiException refusal(@NotNull final ApiException refusal, @NotNull final List<RuleBreach> breaches) {
        final List<Map<String, Object>> members = new ArrayList<>(breaches.size());
        breaches.forEach(breach -> members.add(breach.asMember()));
        return refusal.with("problems", texts(breaches)).with("rules", List.copyOf(members));
    }
}
