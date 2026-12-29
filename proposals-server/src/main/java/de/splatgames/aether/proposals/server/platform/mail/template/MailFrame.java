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

package de.splatgames.aether.proposals.server.platform.mail.template;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.util.HtmlUtils;

/**
 * The HTML around the paragraphs of every mail, and the pieces it is made of.
 *
 * <p>Mail programs drop most of CSS and block what a mail would load, so every element carries its own inline style,
 * the layout is made of tables, and nothing is fetched from anywhere: no image, no font, no style sheet. The colors
 * are light, with the lime of the product only as the background of the one button, its text in deep olive, and
 * links in moss.
 *
 * <h2>Thread safety</h2>
 * Stateless; safe from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MailFrame {

    /**
     * A place in the frame or in a piece, filled in one pass.
     */
    @NotNull
    private static final Pattern PLACE = Pattern.compile("\\{([a-z]+)}");

    /**
     * The whole document. Its places are filled with HTML that is already escaped.
     */
    @NotNull
    private static final String DOCUMENT = """
            <!DOCTYPE html>
            <html lang="{language}">
            <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width">
            <meta name="color-scheme" content="light">
            <title>{subject}</title>
            </head>
            <body style="margin:0;padding:0;background:#f4f5ef">
            <table role="presentation" width="100%" cellspacing="0" cellpadding="0" bgcolor="#f4f5ef">
            <tr><td align="center" style="padding:40px 16px">
            <table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="max-width:560px">
            <tr><td style="padding:0 0 16px;font:600 15px/1.4 Arial,sans-serif;color:#2b3a00">Aether Proposals</td></tr>
            <tr><td bgcolor="#ffffff" style="padding:32px;border:1px solid #dfe3d3;border-radius:12px">
            <h1 style="margin:0 0 20px;font:600 22px/1.3 Arial,sans-serif;color:#1c2200">{subject}</h1>
            {content}</td></tr>
            <tr><td style="padding:20px 0 0;font:400 13px/1.5 Arial,sans-serif;color:#5b6150">{footer}</td></tr>
            </table>
            </td></tr>
            </table>
            </body>
            </html>
            """;

    /**
     * An ordinary paragraph.
     */
    @NotNull
    private static final String PARAGRAPH =
            "<p style=\"margin:0 0 20px;font:400 16px/1.6 Arial,sans-serif;color:#3b4030\">{text}</p>\n";

    /**
     * A code to type, shown large.
     */
    @NotNull
    private static final String CODE = "<p style=\"margin:0 0 20px;font:700 30px/1.3 Consolas,Menlo,monospace;"
            + "letter-spacing:4px;color:#1c2200\">{text}</p>\n";

    /**
     * The one button of a mail.
     */
    @NotNull
    private static final String BUTTON = "<p style=\"margin:0 0 20px\"><a href=\"{href}\" style=\"display:inline-block;"
            + "padding:12px 20px;border-radius:8px;background:#a7c814;font:600 16px/1.2 Arial,sans-serif;"
            + "color:#2b3a00;text-decoration:none\">{text}</a></p>\n";

    /**
     * A list, opened; the items follow, then {@link #LIST_END}.
     */
    @NotNull
    private static final String LIST_START =
            "<ul style=\"margin:0 0 20px;padding:0 0 0 20px;font:400 16px/1.6 Arial,sans-serif;color:#3b4030\">\n";

    /**
     * One item of a list.
     */
    @NotNull
    private static final String LIST_ITEM = "<li style=\"margin:0 0 6px\">{text}</li>\n";

    /**
     * The end of a list.
     */
    @NotNull
    private static final String LIST_END = "</ul>\n";

    /**
     * A quiet link in the foot.
     */
    @NotNull
    private static final String FOOT_LINK = "<a href=\"{href}\" style=\"color:#607a06\">{text}</a>";

    /**
     * Prevents instances; the class has only static methods.
     */
    private MailFrame() {
        // Only static methods.
    }

    /**
     * Writes the whole document.
     *
     * @param language the language tag, plain
     * @param subject  the subject, plain
     * @param content  the paragraphs, as HTML
     * @param footer   the foot, as HTML
     * @return the document
     */
    @NotNull
    static String document(@NotNull final String language, @NotNull final String subject,
                           @NotNull final String content, @NotNull final String footer) {
        return filled(DOCUMENT, Map.of("language", escape(language), "subject", escape(subject),
                "content", content, "footer", footer));
    }

    /**
     * Writes an ordinary paragraph.
     *
     * @param html the text, as HTML
     * @return the paragraph
     */
    @NotNull
    static String paragraph(@NotNull final String html) {
        return filled(PARAGRAPH, Map.of("text", html));
    }

    /**
     * Writes a code, large.
     *
     * @param code the code, plain
     * @return the paragraph
     */
    @NotNull
    static String code(@NotNull final String code) {
        return filled(CODE, Map.of("text", escape(code)));
    }

    /**
     * Writes the button.
     *
     * @param href  the address it opens, plain and already checked to be http or https
     * @param words what it says, plain
     * @return the paragraph with the button
     */
    @NotNull
    static String button(@NotNull final String href, @NotNull final String words) {
        return filled(BUTTON, Map.of("href", escape(href), "text", escape(words)));
    }

    /**
     * Writes a list.
     *
     * @param items the items, plain
     * @return the list
     */
    @NotNull
    static String list(@NotNull final Iterable<String> items) {
        final StringBuilder html = new StringBuilder(LIST_START);
        for (final String item : items) {
            html.append(filled(LIST_ITEM, Map.of("text", escape(item))));
        }
        return html.append(LIST_END).toString();
    }

    /**
     * Writes a quiet link for the foot.
     *
     * @param href  the address, plain and already checked
     * @param words what it says, plain
     * @return the link
     */
    @NotNull
    static String footLink(@NotNull final String href, @NotNull final String words) {
        return filled(FOOT_LINK, Map.of("href", escape(href), "text", escape(words)));
    }

    /**
     * Writes a text so that HTML shows it as it is, quotes included, so it is safe in element content and in quoted
     * attribute values alike.
     *
     * @param text the text
     * @return the text for HTML
     */
    @NotNull
    static String escape(@NotNull final String text) {
        return HtmlUtils.htmlEscape(text, StandardCharsets.UTF_8.name());
    }

    /**
     * Puts values into a piece in one pass, so nothing in a value is taken for a place.
     *
     * @param piece  the piece
     * @param values the values, as they are to stand
     * @return the piece with the values
     */
    @NotNull
    private static String filled(@NotNull final String piece, @NotNull final Map<String, String> values) {
        return PLACE.matcher(piece).replaceAll(match -> Matcher.quoteReplacement(values.get(match.group(1))));
    }
}
