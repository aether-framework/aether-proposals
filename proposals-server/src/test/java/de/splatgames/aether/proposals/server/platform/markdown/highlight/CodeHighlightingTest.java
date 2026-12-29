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

package de.splatgames.aether.proposals.server.platform.markdown.highlight;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

/**
 * Checks that a highlighter that throws, hangs, returns broken spans or is given too much code never breaks a block:
 * the block falls back to plain text, the failure is logged once, and the result always covers the code exactly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeHighlightingTest {

    /**
     * A fence the fake highlighters take.
     */
    private static final FenceInfo FAKE = FenceInfo.parse("fake");

    /**
     * Collects what highlighting logs.
     */
    private final ListAppender<ILoggingEvent> log = new ListAppender<>();

    /**
     * The logger of the class under test.
     */
    private final Logger logger = (Logger) LoggerFactory.getLogger(CodeHighlighting.class);

    /**
     * Attaches the log collector.
     */
    @BeforeEach
    void listen() {
        this.log.start();
        this.logger.addAppender(this.log);
    }

    /**
     * Detaches the log collector.
     */
    @AfterEach
    void stopListening() {
        this.logger.detachAppender(this.log);
    }

    /**
     * A budget no machine uses up, for tests that expect a highlighter to be heard.
     */
    private static final Duration PATIENT = Duration.ofMinutes(10);

    /**
     * Creates highlighting with one fake highlighter and budgets it cannot run out of.
     *
     * @param checks    whether the fake checks its language
     * @param highlight what the fake does
     * @return the highlighting
     */
    @NotNull
    private static CodeHighlighting with(final boolean checks,
                                         @NotNull final BiFunction<String, HighlightDeadline, Highlighting> highlight) {
        return new CodeHighlighting(List.of(new Fake(Set.of("fake"), checks, highlight)), PATIENT, PATIENT);
    }

    @Test
    @DisplayName("spans with gaps are filled with plain pieces and neighbors of one role are merged")
    void fillsGaps() {
        try (CodeHighlighting highlighting = with(false, (code, deadline) -> Highlighting.of(List.of(
                new TokenSpan(1, 2, TokenRole.NAME), new TokenSpan(2, 3, TokenRole.NAME),
                new TokenSpan(4, 4, TokenRole.STRING))))) {
            final HighlightedCode result = highlighting.highlight(FAKE, "abcdef", highlighting.startText());

            assertThat(result.segments()).containsExactly(new TokenSpan(0, 1, TokenRole.PLAIN),
                    new TokenSpan(1, 3, TokenRole.NAME), new TokenSpan(3, 6, TokenRole.PLAIN));
        }
    }

    @Test
    @DisplayName("a highlighter that throws gives plain code, and only its first failure is a warning")
    void throwing() {
        try (CodeHighlighting highlighting = with(true, (code, deadline) -> {
            throw new IllegalStateException("broken");
        })) {
            final HighlightedCode first = highlighting.highlight(FAKE, "x = 1", highlighting.startText());
            final HighlightedCode second = highlighting.highlight(FAKE, "y = 2", highlighting.startText());

            assertThat(first).isEqualTo(HighlightedCode.plain(FAKE, "x = 1"));
            assertThat(second).isEqualTo(HighlightedCode.plain(FAKE, "y = 2"));
            assertThat(this.log.list).filteredOn(event -> event.getLevel() == Level.WARN).hasSize(1)
                    .allSatisfy(event -> assertThat(event.getFormattedMessage()).contains(Fake.class.getName())
                            .doesNotContain("x = 1"));
        }
    }

    @Test
    @DisplayName("a highlighter that fails with an error gives plain code")
    void error() {
        try (CodeHighlighting highlighting = with(false, (code, deadline) -> {
            throw new StackOverflowError();
        })) {
            assertThat(highlighting.highlight(FAKE, "x", highlighting.startText()))
                    .isEqualTo(HighlightedCode.plain(FAKE, "x"));
        }
    }

    @Test
    @DisplayName("a highlighter that runs too long gives plain code and is interrupted")
    void timeout() throws InterruptedException {
        final CountDownLatch interrupted = new CountDownLatch(1);
        try (CodeHighlighting highlighting = new CodeHighlighting(List.of(new Fake(Set.of("fake"), true,
                (code, deadline) -> {
            try {
                new CountDownLatch(1).await();
            } catch (final InterruptedException stopped) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return Highlighting.of(List.of());
        })), Duration.ofMillis(100), Duration.ofMillis(300))) {
            final long start = System.nanoTime();
            final HighlightedCode result = highlighting.highlight(FAKE, "slow", highlighting.startText());

            assertThat(result).isEqualTo(HighlightedCode.plain(FAKE, "slow"));
            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(2));
            assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("once the time of a text is used up, its remaining blocks are plain without asking")
    void textBudget() {
        final AtomicLong nanos = new AtomicLong();
        final AtomicInteger calls = new AtomicInteger();
        final Duration step = Duration.ofHours(1);
        try (CodeHighlighting highlighting = new CodeHighlighting(List.of(new Fake(Set.of("fake"), false,
                (code, deadline) -> {
                    calls.incrementAndGet();
                    nanos.addAndGet(step.toNanos());
                    return Highlighting.of(List.of(new TokenSpan(0, code.length(), TokenRole.NAME)));
                })), new HighlightSettings(step.multipliedBy(10), Duration.ofMinutes(210), PATIENT, PATIENT),
                nanos::get)) {
            final HighlightDeadline text = highlighting.startText();
            for (int block = 0; block < 6; block++) {
                highlighting.highlight(FAKE, "busy", text);
            }

            assertThat(text.expired()).isTrue();
            assertThat(calls.get()).isEqualTo(4);
            assertThat(highlighting.highlight(FAKE, "busy", text)).isEqualTo(HighlightedCode.plain(FAKE, "busy"));
        }
    }

    @Test
    @DisplayName("spans out of order, overlapping, past the end or splitting a surrogate pair give plain code")
    void brokenSpans() {
        final List<List<TokenSpan>> broken = List.of(
                List.of(new TokenSpan(2, 3, TokenRole.NAME), new TokenSpan(0, 1, TokenRole.NAME)),
                List.of(new TokenSpan(0, 2, TokenRole.NAME), new TokenSpan(1, 3, TokenRole.NAME)),
                List.of(new TokenSpan(0, 9, TokenRole.NAME)),
                List.of(new TokenSpan(0, 2, TokenRole.NAME)));
        for (final List<TokenSpan> spans : broken) {
            try (CodeHighlighting highlighting = with(false, (code, deadline) -> Highlighting.of(spans))) {
                final String code = "a\uD83D\uDE00b";

                assertThat(highlighting.highlight(FAKE, code, highlighting.startText())).as(spans.toString())
                        .isEqualTo(HighlightedCode.plain(FAKE, code));
            }
        }
    }

    @Test
    @DisplayName("code longer than the limit is plain and never reaches the highlighter")
    void sizeLimit() {
        final AtomicInteger calls = new AtomicInteger();
        try (CodeHighlighting highlighting = with(false, (code, deadline) -> {
            calls.incrementAndGet();
            return Highlighting.of(List.of());
        })) {
            final String code = "x".repeat(CodeHighlighting.MAX_CODE_LENGTH + 1);

            assertThat(highlighting.highlight(FAKE, code, highlighting.startText()).segments()).hasSize(1);
            assertThat(calls.get()).isZero();
        }
    }

    @Test
    @DisplayName("the first problem counts only for a checking highlighter and a block that does not opt out")
    void problems() {
        final BiFunction<String, HighlightDeadline, Highlighting> invalid = (code, deadline) -> new Highlighting(
                List.of(new TokenSpan(0, 1, TokenRole.ERROR)), List.of(new CodeDiagnostic(1, 1, "E1", "first"),
                new CodeDiagnostic(2, 1, "E2", "second")));
        try (CodeHighlighting checking = with(true, invalid); CodeHighlighting coloring = with(false, invalid)) {
            final HighlightedCode checked = checking.highlight(FAKE, "!", checking.startText());
            final HighlightedCode skipped = checking.highlight(FenceInfo.parse("fake no-check"), "!",
                    checking.startText());
            final HighlightedCode colored = coloring.highlight(FAKE, "!", coloring.startText());

            assertThat(checked.checked()).isTrue();
            assertThat(checked.problem()).isEqualTo(new CodeDiagnostic(1, 1, "E1", "first"));
            assertThat(skipped.checked()).isFalse();
            assertThat(skipped.problem()).isNull();
            assertThat(skipped.segments()).containsExactly(new TokenSpan(0, 1, TokenRole.ERROR));
            assertThat(colored.problem()).isNull();
        }
    }

    @Test
    @DisplayName("an unknown language, no language and a closed highlighting give plain code")
    void plainCases() {
        final CodeHighlighting highlighting = with(false, (code, deadline) -> Highlighting.of(List.of(
                new TokenSpan(0, code.length(), TokenRole.NAME))));
        assertThat(highlighting.handles("fake")).isTrue();
        assertThat(highlighting.handles("java")).isFalse();
        assertThat(highlighting.highlight(FenceInfo.parse("java"), "x", highlighting.startText()).segments())
                .containsExactly(new TokenSpan(0, 1, TokenRole.PLAIN));
        assertThat(highlighting.highlight(FenceInfo.parse(null), "x", highlighting.startText()).segments())
                .containsExactly(new TokenSpan(0, 1, TokenRole.PLAIN));
        highlighting.close();
        highlighting.close();
        assertThat(highlighting.highlight(FAKE, "x", highlighting.startText()).segments())
                .containsExactly(new TokenSpan(0, 1, TokenRole.PLAIN));
    }

    @Test
    @DisplayName("two highlighters for one language, or a name of the wrong shape, stop the start")
    void registration() {
        final BiFunction<String, HighlightDeadline, Highlighting> none = (code, deadline) -> Highlighting.of(
                List.of());
        assertThatIllegalStateException().isThrownBy(() -> new CodeHighlighting(List.of(
                new Fake(Set.of("fake"), false, none), new Fake(Set.of("fake", "other"), false, none))))
                .withMessageContaining("'fake'");
        assertThatIllegalStateException().isThrownBy(() -> new CodeHighlighting(List.of(
                new Fake(Set.of("Fake"), false, none))));
        assertThatIllegalStateException().isThrownBy(() -> new CodeHighlighting(List.of(
                new Fake(Set.of(), false, none))));
        assertThat(CodeHighlighting.none().handles("xini")).isFalse();
    }

    /**
     * A highlighter whose behavior a test sets.
     *
     * @param names     the languages it takes
     * @param checking  whether it checks
     * @param highlight what it does
     */
    private record Fake(@NotNull Set<String> names, boolean checking,
                        @NotNull BiFunction<String, HighlightDeadline, Highlighting> highlight)
            implements CodeHighlighter {

        /**
         * {@inheritDoc}
         *
         * @return the languages it takes
         */
        @NotNull
        @Override
        public Set<String> languages() {
            return this.names;
        }

        /**
         * {@inheritDoc}
         *
         * @param code     the code
         * @param deadline the deadline
         * @return what the test set
         */
        @NotNull
        @Override
        public Highlighting highlight(@NotNull final String code, @NotNull final HighlightDeadline deadline) {
            return this.highlight.apply(code, deadline);
        }

        /**
         * {@inheritDoc}
         *
         * @return whether the test made it check
         */
        @Override
        public boolean checks() {
            return this.checking;
        }
    }
}
