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

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes the search query parser: whatever a person types, it either parses or is refused with a
 * {@link QueryException} whose range lies in the query; it never fails otherwise, every part it returns lies in the
 * query, and a query it parsed parses again to the same result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QueryParserFuzzTest {

    /**
     * The header fields of the template the fuzzer parses for.
     */
    private static final Set<String> FIELDS = Set.of("target", "author");

    @FuzzTest(maxDuration = "1m")
    void parsesOrRefusesInRange(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final SearchQuery query;
        try {
            query = QueryParser.parse(text, FIELDS);
        } catch (final QueryException refused) {
            assertThat(refused.start()).isBetween(0, text.length());
            assertThat(refused.end()).isBetween(refused.start(), text.length());
            assertThat(refused.getMessage()).isNotBlank();
            return;
        }
        assertThat(query.text().size() + query.filters().size() + query.ranges().size())
                .isLessThanOrEqualTo(QueryParser.MAX_TERMS);
        for (final TextTerm term : query.text()) {
            assertThat(term.end()).isLessThanOrEqualTo(text.length());
            assertThat(text.substring(term.start(), term.end())).contains(term.text());
        }
        for (final Filter filter : query.filters()) {
            assertThat(filter.end()).isLessThanOrEqualTo(text.length());
            assertThat(QueryParser.KEYS.contains(filter.key()) || FIELDS.contains(filter.key())).isTrue();
        }
        assertThat(QueryParser.parse(text, FIELDS)).isEqualTo(query);
    }
}
