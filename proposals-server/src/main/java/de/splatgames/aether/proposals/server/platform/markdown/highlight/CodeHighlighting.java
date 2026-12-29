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

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Finds the {@link CodeHighlighter} for a fenced code block and runs it within a size and a time limit, so that no
 * highlighter can break, slow down or flood a page.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Every {@link CodeHighlighter} bean is used for the languages it names; a language named twice, or a name
 *       that is not lower case letters, digits and {@code + # . _ -}, stops the start with an
 *       {@link IllegalStateException}.</li>
 *   <li>Code longer than {@link #MAX_CODE_LENGTH} characters is shown plain, without asking the highlighter.</li>
 *   <li>A highlighter gets at most a time budget per block, and all blocks of one text together at most a budget per
 *       text; once that is used up, the remaining blocks of the text are shown plain. Coloring
 *       ({@link #highlight}) and checking ({@link #check}) have budgets of their own ({@link HighlightSettings}), the
 *       ones for checking larger, so that a busy machine does not take the author's hint about an example that does
 *       not parse.</li>
 *   <li>A highlighter that throws, fails with an error, runs out of time or returns spans that break the contract
 *       of {@link Highlighting} gives a plain block without a marker. The first failure of each highlighter is logged
 *       as a warning, later ones at debug level; the log never contains the code.</li>
 *   <li>The result always covers the code exactly ({@link HighlightedCode}).</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Thread-safe. Each highlighter call runs on its own virtual thread so that the caller can stop waiting for it.
 * {@link #close()} stops taking calls; it is idempotent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeHighlighter
 */
@Component
@EnableConfigurationProperties(HighlightSettings.class)
public final class CodeHighlighting implements AutoCloseable {

    /**
     * The longest code, in UTF-16 code units, that is given to a highlighter.
     */
    public static final int MAX_CODE_LENGTH = 32_768;

    /**
     * The default of the longest a highlighter may take to color one block.
     */
    @NotNull
    public static final Duration TIME_LIMIT = Duration.ofMillis(250);

    /**
     * The default of the longest coloring may take for all blocks of one text together.
     */
    @NotNull
    public static final Duration TEXT_TIME_LIMIT = Duration.ofSeconds(2);

    /**
     * The default of the longest the check of one block may take.
     */
    @NotNull
    public static final Duration CHECK_TIME_LIMIT = Duration.ofSeconds(5);

    /**
     * The default of the longest the checks of all blocks of one text may take together.
     */
    @NotNull
    public static final Duration TEXT_CHECK_TIME_LIMIT = Duration.ofSeconds(10);

    /**
     * The shape of a fence name a highlighter may take.
     */
    @NotNull
    private static final Pattern LANGUAGE = Pattern.compile("[a-z0-9][a-z0-9+#._-]*");

    /**
     * Where failures are reported.
     */
    @NotNull
    private static final Logger LOGGER = LoggerFactory.getLogger(CodeHighlighting.class);

    /**
     * Highlighting without any highlighter: every block is plain.
     */
    @NotNull
    private static final CodeHighlighting NONE = new CodeHighlighting(List.of(), TIME_LIMIT, TEXT_TIME_LIMIT);

    /**
     * The highlighters by fence name.
     */
    @NotNull
    private final Map<String, CodeHighlighter> byLanguage;

    /**
     * The limit per block.
     */
    @NotNull
    private final Duration timeLimit;

    /**
     * The limit per text.
     */
    @NotNull
    private final Duration textTimeLimit;

    /**
     * The limit per block that is checked.
     */
    @NotNull
    private final Duration checkTimeLimit;

    /**
     * The limit per text for the blocks that are checked.
     */
    @NotNull
    private final Duration textCheckTimeLimit;

    /**
     * The time the limits are measured in, in nanoseconds as {@link System#nanoTime()} counts them.
     */
    @NotNull
    private final LongSupplier ticker;

    /**
     * Runs the highlighter calls, one virtual thread each; {@code null} when there is no highlighter.
     */
    @Nullable
    private final ExecutorService executor;

    /**
     * The highlighters whose first failure has been logged, by class name.
     */
    @NotNull
    private final Set<String> reported = ConcurrentHashMap.newKeySet();

    /**
     * Creates the highlighting with the configured budgets; Spring calls it with every highlighter bean.
     *
     * @param highlighters the highlighters
     * @param settings     the time budgets
     * @throws NullPointerException  if an argument or a highlighter is {@code null}
     * @throws IllegalStateException if two highlighters name the same language, or a name has the wrong shape
     */
    @Autowired
    public CodeHighlighting(@NotNull final List<CodeHighlighter> highlighters,
                            @NotNull final HighlightSettings settings) {
        this(highlighters, settings, System::nanoTime);
    }

    /**
     * Creates the highlighting with the default budgets.
     *
     * @param highlighters the highlighters
     * @throws NullPointerException  if {@code highlighters} or an element is {@code null}
     * @throws IllegalStateException if two highlighters name the same language, or a name has the wrong shape
     */
    public CodeHighlighting(@NotNull final List<CodeHighlighter> highlighters) {
        this(highlighters, new HighlightSettings(TIME_LIMIT, TEXT_TIME_LIMIT, CHECK_TIME_LIMIT, TEXT_CHECK_TIME_LIMIT),
                System::nanoTime);
    }

    /**
     * Creates the highlighting with other time limits, which count for coloring and for checking alike; for tests.
     *
     * @param highlighters  the highlighters
     * @param timeLimit     the limit per block
     * @param textTimeLimit the limit per text
     * @throws NullPointerException     if an argument or a highlighter is {@code null}
     * @throws IllegalArgumentException if a limit is zero or negative
     * @throws IllegalStateException    if two highlighters name the same language, or a name has the wrong shape
     */
    public CodeHighlighting(@NotNull final List<CodeHighlighter> highlighters,
                            @NotNull final Duration timeLimit,
                            @NotNull final Duration textTimeLimit) {
        this(highlighters, new HighlightSettings(timeLimit, textTimeLimit, timeLimit, textTimeLimit),
                System::nanoTime);
    }

    /**
     * Creates the highlighting on a time source of its own.
     *
     * @param highlighters the highlighters
     * @param settings     the time budgets
     * @param ticker       the time in nanoseconds the budgets are measured in
     * @throws NullPointerException  if an argument or a highlighter is {@code null}
     * @throws IllegalStateException if two highlighters name the same language, or a name has the wrong shape
     */
    CodeHighlighting(@NotNull final List<CodeHighlighter> highlighters,
                     @NotNull final HighlightSettings settings,
                     @NotNull final LongSupplier ticker) {
        Objects.requireNonNull(highlighters, "highlighters");
        Objects.requireNonNull(settings, "settings");
        this.ticker = Objects.requireNonNull(ticker, "ticker");
        this.timeLimit = settings.blockBudget();
        this.textTimeLimit = settings.textBudget();
        this.checkTimeLimit = settings.checkBlockBudget();
        this.textCheckTimeLimit = settings.checkTextBudget();
        final Map<String, CodeHighlighter> languages = new HashMap<>();
        for (final CodeHighlighter highlighter : highlighters) {
            Objects.requireNonNull(highlighter, "highlighter");
            final Set<String> names = highlighter.languages();
            if (names.isEmpty()) {
                throw new IllegalStateException(name(highlighter) + " names no language");
            }
            for (final String language : names) {
                if (language == null || !LANGUAGE.matcher(language).matches()) {
                    throw new IllegalStateException(name(highlighter) + " names the language '" + language
                            + "'; use lower case letters, digits and + # . _ -");
                }
                final CodeHighlighter other = languages.putIfAbsent(language, highlighter);
                if (other != null) {
                    throw new IllegalStateException("Both " + name(other) + " and " + name(highlighter)
                            + " highlight '" + language + "'; keep one of them");
                }
            }
        }
        this.byLanguage = Map.copyOf(languages);
        this.executor = languages.isEmpty() ? null
                : Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("code-highlighter-", 0).factory());
    }

    /**
     * Returns highlighting without any highlighter, under which every block is plain.
     *
     * @return the shared instance
     */
    @NotNull
    public static CodeHighlighting none() {
        return NONE;
    }

    /**
     * Tells whether a highlighter takes a language.
     *
     * @param language the fence name in lower case, or {@code null} for a block without one
     * @return {@code true} if a highlighter takes it
     */
    public boolean handles(@Nullable final String language) {
        return language != null && this.byLanguage.containsKey(language);
    }

    /**
     * Tells whether a block is checked, and so belongs to {@link #check} where the outcome of its check matters.
     *
     * @param fence the block's info string, read
     * @return {@code true} if a highlighter that checks takes the block's language and the block does not ask to be
     *         left unchecked
     * @throws NullPointerException if {@code fence} is {@code null}
     */
    public boolean checks(@NotNull final FenceInfo fence) {
        Objects.requireNonNull(fence, "fence");
        final CodeHighlighter highlighter = fence.language() == null ? null : this.byLanguage.get(fence.language());
        return highlighter != null && highlighter.checks() && !fence.skipsCheck();
    }

    /**
     * Starts the time budget of the checks of one text, to be passed to every {@link #check} call for its blocks.
     *
     * @return the deadline of the text's checks
     */
    @NotNull
    public HighlightDeadline startCheck() {
        return HighlightDeadline.after(this.textCheckTimeLimit, this.ticker);
    }

    /**
     * Starts the time budget of one text, to be passed to every {@link #highlight} call for its blocks.
     *
     * @return the deadline of the text
     */
    @NotNull
    public HighlightDeadline startText() {
        return HighlightDeadline.after(this.textTimeLimit, this.ticker);
    }

    /**
     * Highlights one code block.
     *
     * @param fence        the block's info string, read
     * @param code         the code of the block
     * @param textDeadline the deadline of the whole text, from {@link #startText()}
     * @return the block's pieces and check; plain if no highlighter takes the language, the code is too long, the
     *         text's time is up or the highlighter fails
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public HighlightedCode highlight(@NotNull final FenceInfo fence,
                                     @NotNull final String code,
                                     @NotNull final HighlightDeadline textDeadline) {
        return this.run(fence, code, textDeadline, this.timeLimit);
    }

    /**
     * Highlights one code block whose check matters to the person waiting, within the budgets for checking instead of
     * those for coloring. Otherwise as {@link #highlight}.
     *
     * @param fence        the block's info string, read
     * @param code         the code of the block
     * @param textDeadline the deadline of the whole text's checks, from {@link #startCheck()}
     * @return the block's pieces and check; plain under the conditions of {@link #highlight}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public HighlightedCode check(@NotNull final FenceInfo fence,
                                 @NotNull final String code,
                                 @NotNull final HighlightDeadline textDeadline) {
        return this.run(fence, code, textDeadline, this.checkTimeLimit);
    }

    /**
     * Runs the highlighter of a block within a limit.
     *
     * @param fence        the block's info string, read
     * @param code         the code of the block
     * @param textDeadline the deadline of the whole text
     * @param blockLimit   the longest this block may take
     * @return the block's pieces and check, plain where the highlighter is not asked or fails
     * @throws NullPointerException if {@code fence}, {@code code} or {@code textDeadline} is {@code null}
     */
    @NotNull
    private HighlightedCode run(@NotNull final FenceInfo fence,
                                @NotNull final String code,
                                @NotNull final HighlightDeadline textDeadline,
                                @NotNull final Duration blockLimit) {
        Objects.requireNonNull(fence, "fence");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(textDeadline, "textDeadline");
        final CodeHighlighter highlighter = fence.language() == null ? null : this.byLanguage.get(fence.language());
        final ExecutorService runner = this.executor;
        if (highlighter == null || runner == null || code.length() > MAX_CODE_LENGTH || textDeadline.expired()) {
            return HighlightedCode.plain(fence, code);
        }
        final Duration left = textDeadline.remaining();
        final HighlightDeadline deadline = HighlightDeadline.after(left.compareTo(blockLimit) < 0
                ? left : blockLimit, this.ticker);
        final Highlighting result;
        final Future<Highlighting> call;
        try {
            call = runner.submit(() -> highlighter.highlight(code, deadline));
        } catch (final RuntimeException closed) {
            return HighlightedCode.plain(fence, code);
        }
        try {
            result = call.get(Math.max(1, deadline.remaining().toNanos()), TimeUnit.NANOSECONDS);
        } catch (final TimeoutException late) {
            call.cancel(true);
            this.report(highlighter, fence, "took longer than " + blockLimit.toMillis() + " ms", null);
            return HighlightedCode.plain(fence, code);
        } catch (final ExecutionException failure) {
            this.report(highlighter, fence, "failed", failure.getCause());
            return HighlightedCode.plain(fence, code);
        } catch (final InterruptedException interrupted) {
            call.cancel(true);
            Thread.currentThread().interrupt();
            return HighlightedCode.plain(fence, code);
        }
        try {
            final List<TokenSpan> segments = segments(Objects.requireNonNull(result, "the result"), code);
            final boolean checked = highlighter.checks() && !fence.skipsCheck();
            final CodeDiagnostic problem = checked && !result.diagnostics().isEmpty()
                    ? result.diagnostics().getFirst() : null;
            return new HighlightedCode(fence, code, segments, checked, problem);
        } catch (final RuntimeException broken) {
            this.report(highlighter, fence, "returned spans that break the contract", broken);
            return HighlightedCode.plain(fence, code);
        }
    }

    /**
     * Stops taking highlighter calls; later blocks are shown plain. Calling it again does nothing.
     */
    @Override
    public void close() {
        if (this.executor != null) {
            this.executor.shutdownNow();
        }
    }

    /**
     * Turns the spans of a highlighter into pieces that cover the code exactly.
     *
     * @param result what the highlighter returned
     * @param code   the code
     * @return the pieces, adjacent pieces of the same role merged
     * @throws IllegalArgumentException if the spans are out of order, overlap, leave the code or split a surrogate
     *                                  pair
     */
    @NotNull
    private static List<TokenSpan> segments(@NotNull final Highlighting result, @NotNull final String code) {
        final List<TokenSpan> segments = new ArrayList<>();
        int at = 0;
        for (final TokenSpan span : result.spans()) {
            if (span.start() < at || span.end() > code.length()) {
                throw new IllegalArgumentException("The span " + span.start() + ".." + span.end()
                        + " is out of order, overlaps or leaves the code of " + code.length() + " characters");
            }
            if (splitsPair(code, span.start()) || splitsPair(code, span.end())) {
                throw new IllegalArgumentException("The span " + span.start() + ".." + span.end()
                        + " splits a surrogate pair");
            }
            add(segments, at, span.start(), TokenRole.PLAIN);
            add(segments, span.start(), span.end(), span.role());
            at = span.end();
        }
        add(segments, at, code.length(), TokenRole.PLAIN);
        return segments;
    }

    /**
     * Appends a piece, merged into the last one if it has the same role; an empty piece is left out.
     *
     * @param segments the pieces so far
     * @param start    where the piece begins
     * @param end      where it ends
     * @param role     its role
     */
    private static void add(@NotNull final List<TokenSpan> segments, final int start, final int end,
                            @NotNull final TokenRole role) {
        if (start == end) {
            return;
        }
        if (!segments.isEmpty() && segments.getLast().role() == role) {
            final TokenSpan last = segments.removeLast();
            segments.add(new TokenSpan(last.start(), end, role));
            return;
        }
        segments.add(new TokenSpan(start, end, role));
    }

    /**
     * Tells whether an offset lies between the two halves of a surrogate pair.
     *
     * @param code   the code
     * @param offset the offset
     * @return {@code true} if the offset splits a pair
     */
    private static boolean splitsPair(@NotNull final String code, final int offset) {
        return offset > 0 && offset < code.length() && Character.isHighSurrogate(code.charAt(offset - 1))
                && Character.isLowSurrogate(code.charAt(offset));
    }

    /**
     * Logs a failure of a highlighter: the first one of each highlighter as a warning, later ones at debug level.
     *
     * @param highlighter the highlighter
     * @param fence       the block it failed on
     * @param what        what went wrong
     * @param cause       the exception, or {@code null}
     */
    private void report(@NotNull final CodeHighlighter highlighter, @NotNull final FenceInfo fence,
                        @NotNull final String what, @Nullable final Throwable cause) {
        final String name = name(highlighter);
        if (this.reported.add(name)) {
            LOGGER.warn("The code highlighter {} {} on a '{}' block, which is shown plain; further failures of it "
                    + "are logged at debug level", name, what, fence.language(), cause);
        } else {
            LOGGER.debug("The code highlighter {} {} on a '{}' block, which is shown plain", name, what,
                    fence.language(), cause);
        }
    }

    /**
     * Names a highlighter for a message.
     *
     * @param highlighter the highlighter
     * @return its class name
     */
    @NotNull
    private static String name(@NotNull final CodeHighlighter highlighter) {
        return highlighter.getClass().getName();
    }
}
