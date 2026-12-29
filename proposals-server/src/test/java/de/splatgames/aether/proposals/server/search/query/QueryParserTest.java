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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the search query parser: what each form means, and that unknown keys and bad values are refused by name
 * instead of being ignored.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QueryParserTest {

    /**
     * The header fields of the template the tests parse for.
     */
    private static final Set<String> FIELDS = Set.of("target", "language-level");

    /**
     * Parses a query for the test template.
     *
     * @param text the query
     * @return the query
     */
    @NotNull
    private static SearchQuery parse(@NotNull final String text) {
        return QueryParser.parse(text, FIELDS);
    }

    @Test
    void emptyQueryMatchesEverything() {
        assertThat(parse("").isEmpty()).isTrue();
        assertThat(parse("   \t ").isEmpty()).isTrue();
    }

    @Test
    void wordsPhrasesAndNegations() {
        final SearchQuery query = parse("pattern \"exhaustive match\" -draft -\"old text\"");

        assertThat(query.text()).extracting(TextTerm::text)
                .containsExactly("pattern", "exhaustive match", "draft", "old text");
        assertThat(query.text()).extracting(TextTerm::phrase).containsExactly(false, true, false, true);
        assertThat(query.text()).extracting(TextTerm::negated).containsExactly(false, false, true, true);
        assertThat(query.text().get(1).start()).isEqualTo(8);
        assertThat(query.text().get(1).end()).isEqualTo(26);
    }

    @Test
    void filtersAndSort() {
        final SearchQuery query = parse("IS:review group:kabuki target:0.3.0 -by:me sort:Number is:\"Stage 1: Draft\"");

        assertThat(query.filters()).extracting(Filter::key)
                .containsExactly("is", "group", "target", "by", "is");
        assertThat(query.filters()).extracting(Filter::value)
                .containsExactly("review", "kabuki", "0.3.0", "me", "Stage 1: Draft");
        assertThat(query.filters("by").getFirst().negated()).isTrue();
        assertThat(query.sort()).isEqualTo(SortOrder.NUMBER);
        assertThat(query.text()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"4", "#4", "0004", "XIP-0004", "xip-4"})
    void numbersAloneAreJumps(@NotNull final String text) {
        final TextTerm jump = parse(text).jump();

        assertThat(jump).isNotNull();
        assertThat(jump.number()).isEqualTo(4);
    }

    @Test
    void prefixIsKeptForTheSearchToCheck() {
        assertThat(parse("XIP-0004").jump().prefix()).isEqualTo("XIP");
        assertThat(parse("4").jump().prefix()).isNull();
        assertThat(parse("4 pattern").jump()).isNull();
        assertThat(parse("-4").jump()).isNull();
        assertThat(parse("\"4\"").jump()).isNull();
    }

    @Test
    void rangesAloneAndWithKey() {
        final SearchQuery query = parse("10..20 100.. ..9 number:7 -number:3..5");

        assertThat(query.ranges()).containsExactly(new NumberRange(10, 20, false),
                new NumberRange(100, Integer.MAX_VALUE, false), new NumberRange(1, 9, false),
                new NumberRange(7, 7, false), new NumberRange(3, 5, true));
        assertThat(query.text()).isEmpty();
    }

    @Test
    void decidedTakesYears() {
        assertThat(parse("decided:2026").filters("decided")).extracting(Filter::value).containsExactly("2026");
        assertThat(parse("decided:2025..2026").filters("decided")).hasSize(1);
        assertThatThrownBy(() -> parse("decided:last")).isInstanceOf(QueryException.class);
        assertThatThrownBy(() -> parse("decided:2026..2025")).isInstanceOf(QueryException.class);
    }

    @Test
    void unknownKeyIsRefusedByName() {
        assertThatThrownBy(() -> parse("pattern foo:bar"))
                .isInstanceOfSatisfying(QueryException.class, refused -> {
                    assertThat(refused.reason()).isEqualTo(QueryException.Reason.UNKNOWN_KEY);
                    assertThat(refused.key()).isEqualTo("foo");
                    assertThat(refused.start()).isEqualTo(8);
                    assertThat(refused.end()).isEqualTo(15);
                    assertThat(refused.getMessage()).contains("foo:", "is:", "target:", "\"foo:bar\"");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"is:", "sort:", "group:\"\"", "sort:loud", "sort:recent sort:number", "-sort:recent",
            "number:abc", "20..10", "number:20..10"})
    void badValuesAreRefused(@NotNull final String text) {
        assertThatThrownBy(() -> parse(text)).isInstanceOf(QueryException.class);
    }

    @Test
    void colonWordsThatAreNoFiltersStayWords() {
        final SearchQuery query = parse("Note: std::vector http://example.org a:");

        assertThat(query.filters()).isEmpty();
        assertThat(query.text()).extracting(TextTerm::text)
                .containsExactly("Note:", "std::vector", "http://example.org", "a:");
    }

    @Test
    void unclosedQuoteRunsToTheEnd() {
        final SearchQuery query = parse("is:review \"exhaustive mat");

        assertThat(query.text()).extracting(TextTerm::text).containsExactly("exhaustive mat");
        assertThat(query.text().getFirst().phrase()).isTrue();
        assertThat(parse("is:\"Stage 1").filters("is")).extracting(Filter::value).containsExactly("Stage 1");
    }

    @Test
    void limitsAreKept() {
        assertThatThrownBy(() -> parse("a".repeat(QueryParser.MAX_LENGTH + 1))).isInstanceOf(QueryException.class);
        assertThat(parse("a".repeat(QueryParser.MAX_LENGTH)).text()).hasSize(1);
        assertThatThrownBy(() -> parse("w ".repeat(QueryParser.MAX_TERMS + 1))).isInstanceOf(QueryException.class);
        assertThat(parse("w ".repeat(QueryParser.MAX_TERMS)).text()).hasSize(QueryParser.MAX_TERMS);
        assertThatThrownBy(() -> parse("target:" + "x".repeat(QueryParser.MAX_VALUE + 1)))
                .isInstanceOf(QueryException.class);
    }

    @Test
    void loneMinusIsIgnored() {
        assertThat(parse("pattern - match").text()).extracting(TextTerm::text)
                .containsExactly("pattern", "-", "match");
    }
}
