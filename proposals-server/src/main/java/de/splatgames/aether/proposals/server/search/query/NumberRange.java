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

/**
 * A range of proposal numbers, such as {@code 10..20}, {@code 100..} or {@code ..9}, both ends included.
 *
 * @param from    the lowest number, at least 1
 * @param to      the highest number, at least {@code from}
 * @param negated whether it was written with a leading {@code -}, so numbers in it are left out
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record NumberRange(int from, int to, boolean negated) {

    /**
     * Checks the components.
     *
     * @param from    the lowest number
     * @param to      the highest number
     * @param negated whether numbers in the range are left out
     * @throws IllegalArgumentException if {@code from} is below 1 or above {@code to}
     */
    public NumberRange {
        if (from < 1 || to < from) {
            throw new IllegalArgumentException("A range runs from 1 or more up to at least its start");
        }
    }
}
