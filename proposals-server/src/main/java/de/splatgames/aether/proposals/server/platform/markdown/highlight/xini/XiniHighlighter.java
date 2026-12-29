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

package de.splatgames.aether.proposals.server.platform.markdown.highlight.xini;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeDiagnostic;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.CodeHighlighter;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.HighlightDeadline;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.Highlighting;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenRole;
import de.splatgames.aether.proposals.server.platform.markdown.highlight.TokenSpan;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * Colors {@code xini} code blocks with XINI's own parser and reports the first error of an example that does not
 * parse.
 *
 * <p>Every block is parsed as a complete XINI file at the XINI level of language version
 * {@value XiniLanguage#VERSION_MAJOR}.{@value XiniLanguage#VERSION_MINOR}, whether or not it begins with a
 * {@code #xini} marker. The parse is lossless, so the tokens and their blanks and comments cover the code exactly.
 * Token kinds map onto the roles as XINI's language server paints them: comments, directives and modifiers, script
 * keywords, strings and plain values, numbers, section names as types, keys as names, type references, attributes,
 * operators, punctuation, and tokens the lexer rejects as errors. A plain value that is a number, {@code true} or
 * {@code false} is shown as such.
 *
 * <p>Only errors count as problems; warnings and lints of the parse are left out. The parse checks syntax only:
 * names, types and includes are not resolved, so an example that parses can still fail to load.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe; the XINI language instance is immutable and may parse concurrently. The parse polls the
 * deadline and stops when it passes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public final class XiniHighlighter implements CodeHighlighter {

    /**
     * The name examples are parsed under; it shows in no message the reader sees.
     */
    @NotNull
    private static final String FILE_NAME = "example.xini";

    /**
     * A plain value that reads as a number: decimal with optional fraction and exponent, or hexadecimal, octal or
     * binary, with {@code _} between digits; a decimal may carry a short unit, as a duration ({@code 30s}), a size
     * ({@code 4KiB}) or a percentage does.
     */
    @NotNull
    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:0[xX][0-9a-fA-F_]+|0[oO][0-7_]+|0[bB][01_]+"
            + "|[0-9][0-9_]*(?:\\.[0-9_]+)?(?:[eE][+-]?[0-9]+)?(?:[a-zA-Z\u00B5%]{1,4})?)");

    /**
     * Creates the highlighter; Spring calls it, and tests may as well.
     */
    public XiniHighlighter() {
        // Nothing to set up: the XINI language instance is shared.
    }

    /**
     * {@inheritDoc}
     *
     * @return {@code xini}, XINI's own name for its language
     */
    @NotNull
    @Unmodifiable
    @Override
    public Set<String> languages() {
        return Set.of(XiniLanguage.NAME);
    }

    /**
     * {@inheritDoc}
     *
     * @return {@code true}: the parse reports what makes an example invalid
     */
    @Override
    public boolean checks() {
        return true;
    }

    /**
     * {@inheritDoc}
     *
     * @param code     the code of the block
     * @param deadline when the result is no longer wanted; the parse stops when it passes
     * @return a span for every token, blank and comment, and the parse errors in the order of the text
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the parse tree does not reproduce the code, which a lossless parse never does
     */
    @NotNull
    @Override
    public Highlighting highlight(@NotNull final String code, @NotNull final HighlightDeadline deadline) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(deadline, "deadline");
        final XiniParse parse = XiniLanguage.xini().parse(SourceUnit.standalone(SourceText.of(FILE_NAME, code)),
                deadline::expired);
        final List<TokenSpan> spans = new ArrayList<>();
        int position = 0;
        for (SyntaxToken token = parse.tree().root().firstToken(); token != null; token = token.nextToken()) {
            final GreenToken green = token.green();
            for (final GreenTrivia trivia : green.leadingTrivia()) {
                position = add(spans, position, trivia.text().length(), role(trivia.kind()));
            }
            position = add(spans, position, green.tokenText().length(), role(token));
            for (final GreenTrivia trivia : green.trailingTrivia()) {
                position = add(spans, position, trivia.text().length(), role(trivia.kind()));
            }
        }
        if (position != code.length()) {
            throw new IllegalStateException("The parse tree covers " + position + " of " + code.length()
                    + " characters");
        }
        final List<CodeDiagnostic> problems = new ArrayList<>();
        for (final Diagnostic diagnostic : parse.diagnostics().sortedByLocation().errors()) {
            problems.add(problem(diagnostic, code));
        }
        return new Highlighting(spans, problems);
    }

    /**
     * Adds the span of one piece.
     *
     * @param spans    the spans so far
     * @param position where the piece begins
     * @param length   its length
     * @param role     its role
     * @return where the next piece begins
     */
    private static int add(@NotNull final List<TokenSpan> spans, final int position, final int length,
                           @NotNull final TokenRole role) {
        if (length > 0) {
            spans.add(new TokenSpan(position, position + length, role));
        }
        return position + length;
    }

    /**
     * Gives the role of a token, minding where it stands.
     *
     * @param token the token
     * @return its role
     */
    @NotNull
    private static TokenRole role(@NotNull final SyntaxToken token) {
        final XiniKind kind = kind(token.kind());
        if (kind == XiniKind.IDENT) {
            final SyntaxNode parent = token.parent();
            final XiniKind parentKind = kind(parent.kind());
            if (parentKind == XiniKind.TYPE_REFERENCE || parentKind == XiniKind.TYPE_QUALIFIER
                    || XiniKindSets.SCRIPT_TYPES.contains(parent.kind())) {
                return TokenRole.TYPE;
            }
            final SyntaxToken previous = token.previousToken();
            if (previous != null && kind(previous.kind()) == XiniKind.AT && attributeSign(previous)) {
                return TokenRole.ANNOTATION;
            }
            return TokenRole.PLAIN;
        }
        if (kind == XiniKind.AT) {
            return attributeSign(token) ? TokenRole.ANNOTATION : TokenRole.OPERATOR;
        }
        if (kind == XiniKind.BARE_VALUE) {
            final String text = token.green().tokenText().strip();
            if (NUMBER.matcher(text).matches()) {
                return TokenRole.NUMBER;
            }
            return "true".equals(text) || "false".equals(text) ? TokenRole.KEYWORD : TokenRole.STRING;
        }
        return role(token.kind());
    }

    /**
     * Tells whether an {@code @} opens an attribute: a name follows it and none stands right before it.
     *
     * @param at the {@code @} token
     * @return {@code true} for the sign of an attribute
     */
    private static boolean attributeSign(@NotNull final SyntaxToken at) {
        final SyntaxToken next = at.nextToken();
        final SyntaxToken previous = at.previousToken();
        return next != null && kind(next.kind()) == XiniKind.IDENT && next.green().leadingLength() == 0
                && at.green().trailingLength() == 0
                && (previous == null || kind(previous.kind()) != XiniKind.IDENT);
    }

    /**
     * Gives the role of a kind, without looking at where the token stands.
     *
     * @param syntaxKind the kind
     * @return its role
     */
    @NotNull
    private static TokenRole role(@NotNull final SyntaxKind syntaxKind) {
        if (XiniKindSets.COMMENTS.contains(syntaxKind)) {
            return TokenRole.COMMENT;
        }
        if (XiniKindSets.DIRECTIVE_KEYWORDS.contains(syntaxKind) || XiniKindSets.MODIFIERS.contains(syntaxKind)
                || XiniKindSets.SCRIPT_KEYWORDS.contains(syntaxKind)
                || XiniKindSets.ITEM_KEYWORDS.contains(syntaxKind)) {
            return TokenRole.KEYWORD;
        }
        if (XiniKindSets.STRINGS.contains(syntaxKind)) {
            return TokenRole.STRING;
        }
        if (XiniKindSets.NUMBER_LITERALS.contains(syntaxKind)) {
            return TokenRole.NUMBER;
        }
        final XiniKind kind = kind(syntaxKind);
        if (kind == null) {
            return TokenRole.PLAIN;
        }
        return switch (kind) {
            case KW_MUT, KW_UNIT, KW_PUB -> TokenRole.KEYWORD;
            case TEMPLATE_START, TEMPLATE_TEXT, TEMPLATE_END -> TokenRole.STRING;
            case SECTION_TEXT -> TokenRole.TYPE;
            case KEY_TEXT -> TokenRole.NAME;
            case ERROR_TOKEN -> TokenRole.ERROR;
            case L_BRACKET, R_BRACKET, L_PAREN, R_PAREN, L_BRACE, R_BRACE, DOT, COMMA, SEMI, COLON_COLON,
                 SCRIPT_OPEN, SCRIPT_CLOSE, INTERPOLATION_OPEN, INTERPOLATION_CLOSE -> TokenRole.PUNCTUATION;
            case EQUALS, COLON, LT, GT, QUESTION, ARROW, DOT_DOT, DOT_DOT_EQ, FAT_ARROW, EQ_EQ, BANG_EQ, LT_EQ, PLUS,
                 MINUS, STAR, SLASH, PERCENT, PLUS_PERCENT, MINUS_PERCENT, STAR_PERCENT, PLUS_PIPE, MINUS_PIPE,
                 STAR_PIPE, AMP, PIPE, CARET, BANG, SHL, AMP_AMP, PIPE_PIPE, QUESTION_QUESTION, PLUS_EQ, MINUS_EQ,
                 STAR_EQ, SLASH_EQ, PERCENT_EQ, AMP_EQ, PIPE_EQ, CARET_EQ, SHL_EQ, GT_EQ, SHR, SHR_EQ, AT ->
                    TokenRole.OPERATOR;
            default -> TokenRole.PLAIN;
        };
    }

    /**
     * Finds the XINI constant of a kind.
     *
     * @param kind the kind
     * @return the constant, or {@code null} for a kind XINI does not define
     */
    @Nullable
    private static XiniKind kind(@NotNull final SyntaxKind kind) {
        try {
            return XiniKind.of(kind);
        } catch (final IllegalArgumentException foreign) {
            return null;
        }
    }

    /**
     * Turns a parse error into a problem with a line and a column.
     *
     * @param diagnostic the error
     * @param code       the code it was found in
     * @return the problem; at line 1, column 1 for an error without a place
     */
    @NotNull
    private static CodeDiagnostic problem(@NotNull final Diagnostic diagnostic, @NotNull final String code) {
        final Span span = diagnostic.anchorSpan();
        final int offset = span == null ? 0 : Math.clamp(span.range().start(), 0, code.length());
        int line = 1;
        int lineStart = 0;
        for (int at = 0; at < offset; at++) {
            final char character = code.charAt(at);
            if (character == '\n' || (character == '\r' && (at + 1 >= code.length() || code.charAt(at + 1) != '\n'))) {
                line++;
                lineStart = at + 1;
            }
        }
        final DiagnosticCode id = diagnostic.code();
        return new CodeDiagnostic(line, code.codePointCount(lineStart, offset) + 1, id == null ? null : id.id(),
                diagnostic.message().toPlainString());
    }
}
