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

package de.splatgames.aether.proposals.server.publicpage;

import de.splatgames.aether.proposals.server.discussion.Discussion;
import de.splatgames.aether.proposals.server.discussion.anchor.Anchor;
import de.splatgames.aether.proposals.server.discussion.concern.Concern;
import de.splatgames.aether.proposals.server.discussion.concern.ConcernState;
import de.splatgames.aether.proposals.server.discussion.post.Post;
import de.splatgames.aether.proposals.server.discussion.post.PostKind;
import de.splatgames.aether.proposals.server.discussion.web.DiscussionBodies.DecisionView;
import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.markdown.MarkdownRenderer;
import de.splatgames.aether.proposals.server.platform.markdown.UnrenderableMarkdownException;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.Visibility;
import de.splatgames.aether.proposals.server.project.listing.ListedProject;
import de.splatgames.aether.proposals.server.project.people.PersonName;
import de.splatgames.aether.proposals.server.proposal.Located;
import de.splatgames.aether.proposals.server.proposal.PublishedVersion;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.revision.Revision;
import de.splatgames.aether.proposals.server.publicpage.PublicPageReader.HistoryData;
import de.splatgames.aether.proposals.server.publicpage.PublicPageReader.PageData;
import de.splatgames.aether.proposals.server.publicpage.PublicPageReader.ProjectData;
import de.splatgames.aether.proposals.server.publicpage.PublicPageReader.ProposalData;
import de.splatgames.aether.proposals.server.publicpage.PublicPageReader.TopicData;
import de.splatgames.aether.proposals.server.publicpage.PublicPageReader.TopicsData;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.StateKind;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriUtils;

/**
 * Writes the markup of the public pages: their head with the title and the link preview, and their content.
 *
 * <p>Every text from people goes through {@link Html#text(String)} or {@link Html#attribute(String, String)}; Markdown
 * goes through the {@link MarkdownRenderer}, which escapes the HTML written in it and drops unsafe links. The content
 * uses the browser application's style sheet, so the page looks like the product; it needs no script.
 *
 * <p>The class is thread-safe; it holds only the thread-safe renderer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class PublicPageWriter {

    /**
     * The longest description a link preview gets, in characters.
     */
    static final int DESCRIPTION_LENGTH = 200;

    /**
     * A tag in rendered Markdown that ends a block or a line, which reads as a space.
     */
    @NotNull
    private static final Pattern BREAK = Pattern.compile(
            "</?(?:p|br|li|ul|ol|h[1-6]|pre|blockquote|table|tr|td|th|div|hr|dt|dd)\\b[^>]*>",
            Pattern.CASE_INSENSITIVE);

    /**
     * Any other tag in rendered Markdown, which reads as nothing.
     */
    @NotNull
    private static final Pattern TAG = Pattern.compile("<[^>]*>");

    /**
     * A run of white space.
     */
    @NotNull
    private static final Pattern SPACE = Pattern.compile("\\s+");

    /**
     * The opening of every icon: the stroke icons of the browser application's icon set (Lucide, ISC license).
     */
    @NotNull
    private static final String ICON = "<svg class=\"pp-icon\" xmlns=\"http://www.w3.org/2000/svg\" width=\"16\" "
            + "height=\"16\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2\" "
            + "stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\" focusable=\"false\">";

    /**
     * The icon of each kind of state, as the browser application shows it.
     */
    @NotNull
    private static final Map<StateKind, String> STATE_ICONS = Map.of(
            StateKind.DRAFT, "<path d=\"M21.174 6.812a1 1 0 0 0-3.986-3.987L3.842 16.174a2 2 0 0 0-.5.83l-1.321 "
                    + "4.352a.5.5 0 0 0 .623.622l4.353-1.32a2 2 0 0 0 .83-.497z\"/><path d=\"m15 5 4 4\"/>",
            StateKind.REVIEW, "<path d=\"M2.062 12.348a1 1 0 0 1 0-.696 10.75 10.75 0 0 1 19.876 0 1 1 0 0 1 0 "
                    + ".696 10.75 10.75 0 0 1-19.876 0\"/><circle cx=\"12\" cy=\"12\" r=\"3\"/>",
            StateKind.PARKED, "<rect x=\"14\" y=\"3\" width=\"5\" height=\"18\" rx=\"1\"/><rect x=\"5\" y=\"3\" "
                    + "width=\"5\" height=\"18\" rx=\"1\"/>",
            StateKind.ACCEPTED, "<path d=\"M20 6 9 17l-5-5\"/>",
            StateKind.DELIVERED, "<path d=\"M11 21.73a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 "
                    + "0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73z\"/><path d=\"M12 22V12\"/><polyline "
                    + "points=\"3.29 7 12 12 20.71 7\"/><path d=\"m7.5 4.27 9 5.15\"/>",
            StateKind.CLOSED, "<circle cx=\"12\" cy=\"12\" r=\"10\"/><path d=\"M4.929 4.929 19.07 19.071\"/>");

    /**
     * The icon of an open concern.
     */
    private static final String ALERT_ICON = "<path d=\"m21.73 18-8-14a2 2 0 0 0-3.48 0l-8 14A2 2 0 0 0 4 21h16a2 2 0 "
            + "0 0 1.73-3\"/><path d=\"M12 9v4\"/><path d=\"M12 17h.01\"/>";

    /**
     * The icon of a state the author withdraws to.
     */
    @NotNull
    private static final String WITHDRAWN_ICON = "<path d=\"M9 14 4 9l5-5\"/><path d=\"M4 9h10.5a5.5 5.5 0 0 1 5.5 "
            + "5.5a5.5 5.5 0 0 1-5.5 5.5H11\"/>";

    /**
     * The icon of an open discussion.
     */
    @NotNull
    private static final String OPEN_ICON = "<path d=\"M22 17a2 2 0 0 1-2 2H6.828a2 2 0 0 0-1.414.586l-2.202 2.202A"
            + ".71.71 0 0 1 2 21.286V5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2z\"/>";

    /**
     * Renders Markdown.
     */
    @NotNull
    private final MarkdownRenderer markdown;

    /**
     * Creates the writer.
     *
     * @param markdown renders Markdown
     * @throws NullPointerException if {@code markdown} is {@code null}
     */
    public PublicPageWriter(@NotNull final MarkdownRenderer markdown) {
        this.markdown = Objects.requireNonNull(markdown, "markdown");
    }

    /**
     * Writes a page.
     *
     * @param route   the page's address
     * @param data    what it shows
     * @param texts   the words
     * @param address the instance's public address, without a trailing slash, or empty if none is configured
     * @return the head and the content
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    Written write(@NotNull final PublicRoute route, @NotNull final PageData data, @NotNull final PublicPageTexts texts,
                  @NotNull final Optional<URI> address) {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(texts, "texts");
        Objects.requireNonNull(address, "address");
        final Page page = switch (Objects.requireNonNull(data, "data")) {
            case ProjectData project -> this.project(project, texts);
            case ProposalData proposal -> this.proposal(proposal, texts);
            case HistoryData history -> this.history(history, texts);
            case TopicsData topics -> this.topics(topics, texts);
            case TopicData topic -> this.topic(topic, texts);
        };
        final Html head = new Html().markup("<title>").text(page.title()).markup("</title>");
        meta(head, "name", "description", page.description());
        meta(head, "property", "og:type", page.article() ? "article" : "website");
        meta(head, "property", "og:site_name", texts.text("site"));
        meta(head, "property", "og:title", page.heading());
        meta(head, "property", "og:description", page.description());
        meta(head, "property", "og:locale", texts.previewLocale());
        meta(head, "name", "twitter:card", "summary");
        meta(head, "name", "twitter:title", page.heading());
        meta(head, "name", "twitter:description", page.description());
        address.ifPresent(base -> {
            final String url = base + route.path();
            head.markup("<link rel=\"canonical\"").attribute("href", url).markup(">");
            meta(head, "property", "og:url", url);
        });
        return new Written(head, frame(route, page.project(), page.place(), page.main(), texts));
    }

    /**
     * Writes the page for an address that is no public page, the same for a private and a missing one.
     *
     * @param texts the words
     * @return the head and the content
     * @throws NullPointerException if {@code texts} is {@code null}
     */
    @NotNull
    Written notFound(@NotNull final PublicPageTexts texts) {
        final Html head = new Html().markup("<title>").text(texts.text("title.notFound")).markup("</title>");
        meta(head, "name", "robots", "noindex");
        final Html main = new Html().markup("<h1 class=\"pp-title\">").text(texts.text("notFound.heading"))
                .markup("</h1><p class=\"pp-lede\">").text(texts.text("notFound.body"))
                .markup("</p><p class=\"pp-actions\"><a class=\"pp-link\" href=\"/\">")
                .text(texts.text("notFound.home")).markup("</a></p>");
        return new Written(head, frame(null, null, Place.NONE, main, texts));
    }

    /**
     * Writes an entry page: the instance's name, or the sign-in's note for the sign-in, and the public projects.
     *
     * <p>Only public projects are listed, whatever the list holds, and every text is escaped.
     *
     * @param page     which entry page
     * @param instance the instance's name, or the product's when none is set
     * @param projects the projects to list, in their order
     * @param next     the project the next part of the list starts after, or {@code null} if the list ends here
     * @param texts    the words
     * @param address  the instance's public address, without a trailing slash, or empty if none is configured
     * @return the head and the content
     * @throws NullPointerException if an argument other than {@code next} is {@code null}
     */
    @NotNull
    Written entry(@NotNull final EntryPage page, @NotNull final String instance,
                  @NotNull final List<ListedProject> projects, @Nullable final String next,
                  @NotNull final PublicPageTexts texts, @NotNull final Optional<URI> address) {
        Objects.requireNonNull(page, "page");
        Objects.requireNonNull(instance, "instance");
        Objects.requireNonNull(projects, "projects");
        Objects.requireNonNull(texts, "texts");
        Objects.requireNonNull(address, "address");
        final boolean signIn = page == EntryPage.SIGN_IN;
        final Html main = new Html().markup("<h1 class=\"pp-title\">")
                .text(signIn ? texts.text("entry.signInHeading") : instance).markup("</h1>");
        if (signIn) {
            main.markup("<p class=\"pp-lede\">").text(texts.text("entry.signInBody")).markup("</p>");
        }
        main.markup("<h2 class=\"pp-section-title\">").text(texts.text("entry.projects")).markup("</h2>");
        final List<ListedProject> shown = projects.stream()
                .filter(project -> project.visibility() == Visibility.PUBLIC).toList();
        if (shown.isEmpty()) {
            main.markup("<p class=\"pp-empty\">").text(texts.text("entry.empty")).markup("</p>");
        } else {
            main.markup("<ul class=\"pp-list\">");
            for (final ListedProject project : shown) {
                main.markup("<li><a class=\"pp-row\"").attribute("href", new PublicRoute.ProjectPage(project.key())
                        .path()).markup("><span class=\"pp-row-head\"><span class=\"pp-row-title\">")
                        .text(project.name()).markup("</span></span><span class=\"pp-row-meta\">");
                if (project.description() != null && !project.description().isBlank()) {
                    main.markup("<span>").text(project.description()).markup("</span>");
                }
                main.markup("<span class=\"pp-quiet\">").text(texts.text("entry.open", project.openProposals()))
                        .markup("</span></span></a></li>");
            }
            main.markup("</ul>");
        }
        if (next != null) {
            main.markup("<p class=\"pp-actions\"><a class=\"pp-link\"").attribute("href", EntryPage.PROJECTS.path()
                    + "?after=" + UriUtils.encodeQueryParam(next, StandardCharsets.UTF_8)).markup(">")
                    .text(texts.text("entry.more")).markup("</a></p>");
        }
        if (!signIn) {
            main.markup("<p class=\"pp-lede\">").text(texts.text("entry.scripts")).markup("</p>");
        }
        final String title = signIn ? texts.text("entry.title.signIn", instance) : instance;
        final String description = texts.text("entry.describe", instance);
        final Html head = new Html().markup("<title>").text(title).markup("</title>");
        meta(head, "name", "description", description);
        meta(head, "property", "og:type", "website");
        meta(head, "property", "og:site_name", instance);
        meta(head, "property", "og:title", title);
        meta(head, "property", "og:description", description);
        meta(head, "property", "og:locale", texts.previewLocale());
        address.ifPresent(base -> {
            final String url = base + page.path();
            head.markup("<link rel=\"canonical\"").attribute("href", url).markup(">");
            meta(head, "property", "og:url", url);
        });
        return new Written(head, frame(null, null, Place.NONE, main, texts));
    }

    /**
     * Writes a project's overview.
     *
     * @param data  the project
     * @param texts the words
     * @return the page
     */
    @NotNull
    private Page project(@NotNull final ProjectData data, @NotNull final PublicPageTexts texts) {
        final Project project = data.project();
        final Html main = new Html().markup("<h1 class=\"pp-title\">").text(project.name()).markup("</h1>");
        if (data.proposals().isEmpty()) {
            main.markup("<p class=\"pp-empty\">").text(texts.text("project.empty", project.name())).markup("</p>");
        } else {
            main.markup("<ul class=\"pp-list\">");
            for (final Located located : data.proposals()) {
                main.markup("<li><a class=\"pp-row\"").attribute("href", proposalPath(project, located.proposal()
                        .number())).markup("><span class=\"pp-row-head\"><span class=\"pp-number\">")
                        .text(located.displayNumber()).markup("</span><span class=\"pp-row-title\">")
                        .text(located.proposal().title()).markup("</span></span><span class=\"pp-row-meta\">")
                        .append(state(data.template(), located.proposal().state()));
                if (located.proposal().headRevision() == 0) {
                    main.markup("<span class=\"pp-quiet\">").text(texts.text("project.notPublished"))
                            .markup("</span>");
                }
                main.markup("</span></a></li>");
            }
            main.markup("</ul>");
        }
        if (data.below() != null) {
            main.markup("<p class=\"pp-actions\"><a class=\"pp-link\"").attribute("href", projectPath(project)
                    + "?below=" + data.below()).markup(">").text(texts.text("project.older")).markup("</a></p>");
        }
        return new Page(texts.text("title.project", project.name()), project.name(),
                texts.text("describe.project", project.name()), false, project, Place.PROPOSALS, main);
    }

    /**
     * Writes a proposal.
     *
     * @param data  the proposal
     * @param texts the words
     * @return the page
     */
    @NotNull
    private Page proposal(@NotNull final ProposalData data, @NotNull final PublicPageTexts texts) {
        final Located located = data.located();
        final Project project = located.project();
        final PublishedVersion published = data.published();
        final String title = published == null ? located.proposal().title() : published.revision().content().title();
        final Html main = new Html().markup("<article class=\"pp-proposal\"><h1 class=\"pp-title\">").text(title)
                .markup("</h1><p class=\"pp-state-line\">").append(state(data.template(), located.proposal().state()))
                .markup("<span class=\"pp-number\">").text(located.displayNumber()).markup("</span>");
        if (published != null) {
            main.markup("<span class=\"pp-quiet\">").text(texts.text("proposal.published",
                    published.revision().number(), texts.date(published.revision().createdAt()),
                    name(published.revision().author(), data.names(), texts))).markup("</span>");
        }
        main.markup("<a class=\"pp-link\"").attribute("href", proposalPath(project, located.proposal().number())
                + "/history").markup(">").text(texts.text("proposal.history")).markup("</a></p>");
        if (data.decision() != null) {
            main.append(this.decision(data.decision(), data.template(), data.names(), texts));
        }
        String description = "";
        if (published == null) {
            main.markup("<p class=\"pp-empty\">").text(texts.text("proposal.unpublished")).markup("</p>");
        } else {
            main.append(fields(published, project, data.names(), texts));
            final ProposalContent content = published.revision().content();
            main.markup("<div class=\"prose-proposal pp-prose\">");
            for (final SectionDefinition section : published.template().sections()) {
                final String text = content.section(section.key());
                if (text.isBlank()) {
                    continue;
                }
                final String html = this.render(text);
                if (description.isEmpty()) {
                    description = describe(html);
                }
                main.markup("<h2").attribute("id", "section-" + section.key()).markup(">").text(section.title())
                        .markup("</h2>").sanitized(html);
            }
            main.markup("</div>");
        }
        main.markup("</article>");
        main.markup("<section class=\"pp-discussion\" aria-labelledby=\"pp-discussion\"><h2 id=\"pp-discussion\" "
                + "class=\"pp-section-title\">").text(texts.text("proposal.discussion")).markup("</h2>")
                .append(this.thread(data.posts(), data.more(), data.names(), sectionNames(published), texts))
                .markup("</section>");
        final String heading = located.displayNumber() + " " + title;
        return new Page(texts.text("title.proposal", located.displayNumber(), title, project.name()), heading,
                description.isEmpty() ? heading : description, true, project, Place.PROPOSALS, main);
    }

    /**
     * Writes a proposal's decision.
     *
     * @param decision the decision
     * @param template the template that names the states
     * @param names    the names of people
     * @param texts    the words
     * @return the markup
     */
    @NotNull
    private Html decision(@NotNull final DecisionView decision, @NotNull final TemplateDefinition template,
                          @NotNull final Map<UUID, PersonName> names, @NotNull final PublicPageTexts texts) {
        final Html html = new Html().markup("<section class=\"pp-decision\" aria-labelledby=\"pp-decision\">"
                + "<h2 id=\"pp-decision\" class=\"pp-section-title\">").text(texts.text("proposal.decision"))
                .markup("</h2><p>").text(texts.text("proposal.decided", name(decision.decidedBy(), names, texts),
                        stateName(template, decision.to()), texts.date(decision.decidedAt()), decision.revision()))
                .markup("</p>");
        if (decision.reason() != null && !decision.reason().isBlank()) {
            html.markup("<blockquote class=\"pp-reason\">").sanitized(lines(decision.reason())).markup("</blockquote>");
        }
        return html.markup("</section>");
    }

    /**
     * Writes a proposal's head fields and group, leaving out empty ones.
     *
     * @param published the version
     * @param project   the project
     * @param names     the names of people
     * @param texts     the words
     * @return the markup, empty if every field is empty
     */
    @NotNull
    private static Html fields(@NotNull final PublishedVersion published, @NotNull final Project project,
                               @NotNull final Map<UUID, PersonName> names, @NotNull final PublicPageTexts texts) {
        final ProposalContent content = published.revision().content();
        final Map<String, Html> shown = new LinkedHashMap<>();
        if (content.group() != null) {
            final String group = published.template().groups().stream().filter(found -> found.key()
                    .equals(content.group())).map(GroupDefinition::name).findFirst().orElse(content.group());
            shown.put(texts.text("proposal.group"), new Html().text(group));
        }
        for (final FieldDefinition field : published.template().fields()) {
            final String value = content.field(field.key());
            if (value.isBlank()) {
                continue;
            }
            shown.put(field.name(), fieldValue(field, value, project, names, texts));
        }
        if (shown.isEmpty()) {
            return new Html();
        }
        final Html html = new Html().markup("<dl class=\"pp-fields\">");
        shown.forEach((label, value) -> html.markup("<div><dt>").text(label).markup("</dt><dd>").append(value)
                .markup("</dd></div>"));
        return html.markup("</dl>");
    }

    /**
     * Writes one field's value.
     *
     * @param field   the field
     * @param value   its value, not empty
     * @param project the project
     * @param names   the names of people
     * @param texts   the words
     * @return the markup
     */
    @NotNull
    private static Html fieldValue(@NotNull final FieldDefinition field, @NotNull final String value,
                                   @NotNull final Project project, @NotNull final Map<UUID, PersonName> names,
                                   @NotNull final PublicPageTexts texts) {
        if (field.type() == FieldType.PERSON) {
            final PersonName person = uuid(value).map(names::get).orElse(null);
            return new Html().text(person == null ? texts.text("someone") : display(person));
        }
        if (field.type() == FieldType.PROPOSAL_LINK) {
            final int number;
            try {
                number = Integer.parseInt(value.strip());
            } catch (final NumberFormatException exception) {
                return new Html().text(value);
            }
            return new Html().markup("<a class=\"pp-link\"").attribute("href", proposalPath(project, number))
                    .markup(">").text(project.formatNumber(number)).markup("</a>");
        }
        return plain(value);
    }

    /**
     * Writes a text field's value: as code when the whole value is one code span, as the application shows it, and as
     * text otherwise.
     *
     * @param value the value
     * @return the markup
     */
    @NotNull
    static Html plain(@NotNull final String value) {
        final String stripped = value.strip();
        if (stripped.length() > 2 && stripped.startsWith("`") && stripped.endsWith("`")
                && stripped.indexOf('`', 1) == stripped.length() - 1) {
            return new Html().markup("<code>").text(stripped.substring(1, stripped.length() - 1)).markup("</code>");
        }
        return new Html().text(value);
    }

    /**
     * Reads a person's identifier from a field.
     *
     * @param value the field's value
     * @return the identifier, or empty if the value is none
     */
    @NotNull
    static Optional<UUID> uuid(@NotNull final String value) {
        try {
            return Optional.of(UUID.fromString(value.strip()));
        } catch (final IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /**
     * Writes a proposal's published versions.
     *
     * @param data  the versions
     * @param texts the words
     * @return the page
     */
    @NotNull
    private Page history(@NotNull final HistoryData data, @NotNull final PublicPageTexts texts) {
        final Located located = data.located();
        final Project project = located.project();
        final String heading = texts.text("history.title", located.displayNumber());
        final Html main = new Html().markup("<h1 class=\"pp-title\">").text(heading)
                .markup("</h1><p class=\"pp-lede\">").text(located.proposal().title()).markup("</p>");
        if (data.revisions().isEmpty()) {
            main.markup("<p class=\"pp-empty\">").text(texts.text("history.empty")).markup("</p>");
        } else {
            main.markup("<ol class=\"pp-versions\">");
            for (final Revision revision : data.revisions()) {
                main.markup("<li class=\"pp-version\"><h2 class=\"pp-version-title\">")
                        .text(texts.text("history.version", revision.number())).markup("</h2><p class=\"pp-quiet\">")
                        .text(texts.text("history.by", name(revision.author(), data.names(), texts),
                                texts.date(revision.createdAt()))).markup("</p><p class=\"pp-version-name\">")
                        .text(revision.content().title()).markup("</p>");
                if (!revision.message().isBlank()) {
                    main.markup("<p class=\"pp-version-message\">").sanitized(lines(revision.message()))
                            .markup("</p>");
                }
                main.markup("</li>");
            }
            main.markup("</ol>");
        }
        main.markup("<p class=\"pp-actions\"><a class=\"pp-link\"").attribute("href", proposalPath(project,
                located.proposal().number())).markup(">").text(texts.text("history.back")).markup("</a></p>");
        return new Page(texts.text("title.history", located.displayNumber(), project.name()), heading,
                texts.text("describe.history", located.displayNumber(), located.proposal().title()), false, project,
                Place.PROPOSALS, main);
    }

    /**
     * Writes a project's topics.
     *
     * @param data  the topics
     * @param texts the words
     * @return the page
     */
    @NotNull
    private Page topics(@NotNull final TopicsData data, @NotNull final PublicPageTexts texts) {
        final Project project = data.project();
        final String heading = texts.text("topics.title");
        final Html main = new Html().markup("<h1 class=\"pp-title\">").text(heading).markup("</h1>");
        if (data.topics().isEmpty()) {
            main.markup("<p class=\"pp-empty\">").text(texts.text("topics.empty", project.name())).markup("</p>");
        } else {
            main.markup("<ul class=\"pp-list\">");
            for (final Discussion topic : data.topics()) {
                main.markup("<li><a class=\"pp-row\"").attribute("href", topicPath(project, topic.number()))
                        .markup("><span class=\"pp-row-head\"><span class=\"pp-row-title\">")
                        .text(Objects.requireNonNullElse(topic.title(), "")).markup("</span></span>"
                                + "<span class=\"pp-row-meta\">").append(resolution(topic, texts))
                        .markup("<span class=\"pp-quiet\">").text(texts.text("topics.posts", topic.lastSeq()))
                        .markup("</span><span class=\"pp-quiet\">").text(texts.text("topics.startedBy",
                                name(topic.createdBy(), data.names(), texts), texts.date(topic.createdAt())))
                        .markup("</span></span></a></li>");
            }
            main.markup("</ul>");
        }
        if (data.next() != null) {
            main.markup("<p class=\"pp-actions\"><a class=\"pp-link\"").attribute("href", topicsPath(project)
                    + "?below=" + data.next()).markup(">").text(texts.text("topics.older")).markup("</a></p>");
        }
        return new Page(texts.text("title.topics", project.name()), heading + " · " + project.name(),
                texts.text("describe.topics", project.name()), false, project, Place.TOPICS, main);
    }

    /**
     * Writes a topic.
     *
     * @param data  the topic
     * @param texts the words
     * @return the page
     */
    @NotNull
    private Page topic(@NotNull final TopicData data, @NotNull final PublicPageTexts texts) {
        final Project project = data.project();
        final Discussion topic = data.topic();
        final String title = Objects.requireNonNullElse(topic.title(), "");
        final Html main = new Html().markup("<article class=\"pp-topic\"><h1 class=\"pp-title\">").text(title)
                .markup("</h1><p class=\"pp-state-line\">").append(resolution(topic, texts))
                .markup("<span class=\"pp-quiet\">").text(texts.text("topics.startedBy",
                        name(topic.createdBy(), data.names(), texts), texts.date(topic.createdAt())))
                .markup("</span></p>");
        if (topic.resolution() != null) {
            main.markup("<section class=\"pp-decision\"><p>").text(texts.text("topic.resolvedBy",
                    name(topic.resolution().by(), data.names(), texts), texts.date(topic.resolution().at())))
                    .markup("</p>");
            if (!topic.resolution().note().isBlank()) {
                main.markup("<blockquote class=\"pp-reason\">").sanitized(lines(topic.resolution().note()))
                        .markup("</blockquote>");
            }
            main.markup("</section>");
        }
        if (topic.promotedToNumber() != null) {
            main.markup("<p class=\"pp-actions\"><a class=\"pp-link\"").attribute("href", proposalPath(project,
                    topic.promotedToNumber())).markup(">").text(texts.text("topic.promoted",
                    project.formatNumber(topic.promotedToNumber()))).markup("</a></p>");
        }
        main.append(this.thread(data.posts(), data.more(), data.names(), Map.of(), texts)).markup("</article>");
        final String description = data.posts().isEmpty() ? "" : describe(this.render(data.posts().getFirst().body()));
        return new Page(texts.text("title.topic", title, project.name()), title,
                description.isEmpty() ? texts.text("topic.kind", project.name()) : description, true, project,
                Place.TOPICS, main);
    }

    /**
     * Writes the posts of a discussion, replies under the post they answer.
     *
     * <p>A reply whose post is hidden stands at the top level, in its place in time.
     *
     * @param posts    the visible posts, in order
     * @param more     whether more posts follow
     * @param names    the names of people
     * @param sections the titles of the proposal's sections by key, empty for a general topic
     * @param texts    the words
     * @return the markup
     */
    @NotNull
    private Html thread(@NotNull final List<Post> posts, final boolean more, @NotNull final Map<UUID, PersonName> names,
                        @NotNull final Map<String, String> sections, @NotNull final PublicPageTexts texts) {
        if (posts.isEmpty()) {
            return new Html().markup("<p class=\"pp-empty\">").text(texts.text("discussion.empty")).markup("</p>");
        }
        final Map<Integer, Post> shown = new LinkedHashMap<>();
        posts.forEach(post -> shown.put(post.seq(), post));
        final Map<Integer, List<Post>> replies = new LinkedHashMap<>();
        final List<Post> top = new ArrayList<>();
        for (final Post post : posts) {
            if (post.replyTo() != null && shown.containsKey(post.replyTo())) {
                replies.computeIfAbsent(post.replyTo(), seq -> new ArrayList<>()).add(post);
            } else {
                top.add(post);
            }
        }
        final Html html = new Html().markup("<ol class=\"pp-posts\">");
        for (final Post post : top) {
            html.markup("<li class=\"pp-post\"").attribute("id", "post-" + post.seq()).markup(">")
                    .append(this.post(post, names, sections, texts));
            final List<Post> answers = replies.getOrDefault(post.seq(), List.of());
            if (!answers.isEmpty()) {
                html.markup("<ol class=\"pp-replies\"").attribute("aria-label", texts.text("post.replies",
                        name(post.author(), names, texts))).markup(">");
                for (final Post reply : answers) {
                    html.markup("<li class=\"pp-post\"").attribute("id", "post-" + reply.seq()).markup(">")
                            .append(this.post(reply, names, sections, texts)).markup("</li>");
                }
                html.markup("</ol>");
            }
            html.markup("</li>");
        }
        html.markup("</ol>");
        if (more) {
            html.markup("<p class=\"pp-empty\">").text(texts.text("discussion.more")).markup("</p>");
        }
        return html;
    }

    /**
     * Writes one post.
     *
     * <p>A concern names itself and its state, and a post on a passage shows the passage it quotes, as the application
     * does.
     *
     * @param post     the post
     * @param names    the names of people
     * @param sections the titles of the proposal's sections by key
     * @param texts    the words
     * @return the markup
     */
    @NotNull
    private Html post(@NotNull final Post post, @NotNull final Map<UUID, PersonName> names,
                      @NotNull final Map<String, String> sections, @NotNull final PublicPageTexts texts) {
        final Html html = new Html().markup("<article class=\"pp-post-body\"><p class=\"pp-post-head\">"
                + "<span class=\"pp-author\">").text(name(post.author(), names, texts)).markup("</span>");
        if (post.kind() == PostKind.REVIEW) {
            html.markup("<span class=\"pp-kind\">").text(texts.text("post.review")).markup("</span>");
        } else if (post.kind() == PostKind.DECISION) {
            html.markup("<span class=\"pp-kind pp-kind-decision\">").text(texts.text("post.decision"))
                    .markup("</span>");
        }
        if (post.concern() != null) {
            html.append(concern(post.concern(), texts));
        }
        html.append(time(post.createdAt(), texts));
        if (post.editedAt() != null) {
            html.markup("<span class=\"pp-quiet\">").text(texts.text("edited")).markup("</span>");
        }
        html.markup("</p>");
        final Anchor anchor = post.anchor();
        if (anchor != null && !anchor.quote().isBlank()) {
            html.markup("<figure class=\"pp-passage\"><figcaption>").text(texts.text("post.passage",
                    sections.getOrDefault(anchor.section(), anchor.section()), anchor.revision()))
                    .markup("</figcaption><blockquote>").text(anchor.quote()).markup("</blockquote></figure>");
        }
        return html.markup("<div class=\"prose-proposal pp-prose\">").sanitized(this.render(post.body()))
                .markup("</div></article>");
    }

    /**
     * Writes a concern's mark: the word and its state, each state with an icon of its own.
     *
     * @param concern the concern
     * @param texts   the words
     * @return the markup
     */
    @NotNull
    private static Html concern(@NotNull final Concern concern, @NotNull final PublicPageTexts texts) {
        final Html html = new Html();
        if (concern.state() == ConcernState.OPEN) {
            return html.markup("<span class=\"pp-kind pp-kind-concern\">").markup(ICON + ALERT_ICON + "</svg>")
                    .text(texts.text("post.concern")).markup("</span>");
        }
        html.markup("<span class=\"pp-kind pp-kind-settled\">")
                .markup(ICON + STATE_ICONS.get(StateKind.ACCEPTED) + "</svg>").text(texts.text("post.concern"))
                .markup("</span>");
        if (concern.revision() != null) {
            html.markup("<span class=\"pp-quiet\">").text(texts.text(concern.state() == ConcernState.RESOLVED
                    ? "post.concernResolved" : "post.concernOverruled", concern.revision())).markup("</span>");
        }
        return html;
    }

    /**
     * Reads the titles of a version's sections by key, for the passages posts quote.
     *
     * @param published the version, or {@code null} if none is published
     * @return the titles by key
     */
    @NotNull
    private static Map<String, String> sectionNames(@Nullable final PublishedVersion published) {
        final Map<String, String> titles = new LinkedHashMap<>();
        if (published != null) {
            published.template().sections().forEach(section -> titles.put(section.key(), section.title()));
        }
        return titles;
    }

    /**
     * Writes the frame every page shares: the bar, the project's places, the content and the note about the view.
     *
     * @param route   the page's address, or {@code null} for the page of a missing address
     * @param project the project, or {@code null} for no project
     * @param place   which place of the project the page belongs to
     * @param main    the content
     * @param texts   the words
     * @return the markup
     */
    @NotNull
    private static Html frame(@Nullable final PublicRoute route, @Nullable final Project project,
                              @NotNull final Place place, @NotNull final Html main,
                              @NotNull final PublicPageTexts texts) {
        final Html html = new Html().markup("<div class=\"public-page\"><a class=\"pp-skip\" href=\"#pp-main\">")
                .text(texts.text("skip")).markup("</a><header class=\"pp-bar\"><a class=\"pp-brand\" href=\"/\">"
                        + "<img src=\"/favicon.svg\" alt=\"\" width=\"22\" height=\"22\">").text(texts.text("site"))
                .markup("</a><a class=\"pp-sign-in\"").attribute("href", route == null ? "/sign-in"
                        : "/sign-in?next=" + UriUtils.encodeQueryParam(route.path(), StandardCharsets.UTF_8))
                .markup(">").text(texts.text("signIn")).markup("</a></header><div class=\"pp-frame\">");
        if (project != null) {
            html.markup("<nav class=\"pp-places\"").attribute("aria-label", texts.text("places"))
                    .markup("><a class=\"pp-project\"").attribute("href", projectPath(project)).markup(">")
                    .text(project.name()).markup("</a><span class=\"pp-tabs\">")
                    .append(place(projectPath(project), texts.text("project.proposals"), place == Place.PROPOSALS))
                    .append(place(topicsPath(project), texts.text("project.discussions"), place == Place.TOPICS))
                    .markup("</span></nav>");
        }
        return html.markup("<main id=\"pp-main\" class=\"pp-sheet glass-pane-strong\">").append(main)
                .markup("</main><p class=\"pp-note\">").text(texts.text("readOnly")).markup("</p></div></div>");
    }

    /**
     * Writes a link to one of the project's places.
     *
     * @param href    the address
     * @param label   the place's name
     * @param current whether the page belongs to it
     * @return the markup
     */
    @NotNull
    private static Html place(@NotNull final String href, @NotNull final String label, final boolean current) {
        final Html html = new Html().markup("<a class=\"pp-tab\"").attribute("href", href);
        if (current) {
            html.markup(" aria-current=\"page\"");
        }
        return html.markup(">").text(label).markup("</a>");
    }

    /**
     * Writes a state as icon, word and color.
     *
     * @param template the template that names the state
     * @param key      the state's key
     * @return the markup
     */
    @NotNull
    private static Html state(@NotNull final TemplateDefinition template, @NotNull final String key) {
        final Optional<StateDefinition> state = template.findState(key);
        final StateKind kind = state.map(StateDefinition::kind).orElse(StateKind.DRAFT);
        final String icon = "withdrawn".equals(key) ? WITHDRAWN_ICON : STATE_ICONS.get(kind);
        return new Html().markup("<span class=\"pp-state pp-state-" + kind.code() + "\">" + ICON + icon + "</svg>")
                .text(state.map(StateDefinition::name).orElse(key)).markup("</span>");
    }

    /**
     * Returns a state's name.
     *
     * @param template the template that names the state
     * @param key      the state's key
     * @return its name, or the key if the template no longer has it
     */
    @NotNull
    private static String stateName(@NotNull final TemplateDefinition template, @NotNull final String key) {
        return template.findState(key).map(StateDefinition::name).orElse(key);
    }

    /**
     * Writes whether a topic is open or resolved, as icon, word and color.
     *
     * @param topic the topic
     * @param texts the words
     * @return the markup
     */
    @NotNull
    private static Html resolution(@NotNull final Discussion topic, @NotNull final PublicPageTexts texts) {
        return topic.resolution() == null
                ? new Html().markup("<span class=\"pp-state pp-state-review\">" + ICON + OPEN_ICON + "</svg>")
                        .text(texts.text("topics.open")).markup("</span>")
                : new Html().markup("<span class=\"pp-state pp-state-resolved\">" + ICON
                        + STATE_ICONS.get(StateKind.ACCEPTED) + "</svg>").text(texts.text("topics.resolved"))
                        .markup("</span>");
    }

    /**
     * Writes a moment as a day.
     *
     * @param at    the moment
     * @param texts the words
     * @return the markup
     */
    @NotNull
    private static Html time(@NotNull final Instant at, @NotNull final PublicPageTexts texts) {
        return new Html().markup("<time").attribute("datetime", at.toString()).markup(">").text(texts.date(at))
                .markup("</time>");
    }

    /**
     * Names who acted.
     *
     * @param actor who acted
     * @param names the names the project gives
     * @param texts the words
     * @return their name, with the agent that acted for them, or the word for someone unnamed
     */
    @NotNull
    private static String name(@NotNull final Actor actor, @NotNull final Map<UUID, PersonName> names,
                               @NotNull final PublicPageTexts texts) {
        final PersonName person = names.get(actor.person().value());
        final String name = person == null ? texts.text("someone") : display(person);
        return actor.agent() == null ? name : texts.text("viaAgent", name, actor.agent());
    }

    /**
     * Returns the name a person shows.
     *
     * @param person the person
     * @return their display name, or their username if it is empty
     */
    @NotNull
    private static String display(@NotNull final PersonName person) {
        return person.displayName().isBlank() ? person.username() : person.displayName();
    }

    /**
     * Renders Markdown, or shows it as plain text when it cannot be rendered.
     *
     * @param markdown the Markdown
     * @return safe HTML
     */
    @NotNull
    private String render(@NotNull final String markdown) {
        try {
            return this.markdown.render(markdown);
        } catch (final UnrenderableMarkdownException exception) {
            return "<p class=\"pp-plain\">" + lines(markdown) + "</p>";
        }
    }

    /**
     * Escapes a plain text and keeps its line breaks.
     *
     * @param text the text
     * @return safe HTML
     */
    @NotNull
    private static String lines(@NotNull final String text) {
        return Html.escape(text.strip()).replaceAll("\\r\\n|\\r|\\n", "<br>");
    }

    /**
     * Turns rendered Markdown into the plain text of a link preview.
     *
     * @param html the rendered Markdown
     * @return its text, white space collapsed, at most {@value #DESCRIPTION_LENGTH} characters
     */
    @NotNull
    static String describe(@NotNull final String html) {
        final String text = SPACE.matcher(HtmlUtils.htmlUnescape(TAG.matcher(BREAK.matcher(html)
                .replaceAll(" ")).replaceAll(""))).replaceAll(" ")
                .strip();
        if (text.length() <= DESCRIPTION_LENGTH) {
            return text;
        }
        int end = text.lastIndexOf(' ', DESCRIPTION_LENGTH - 1);
        if (end < DESCRIPTION_LENGTH / 2) {
            end = DESCRIPTION_LENGTH - 1;
        }
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end).strip() + "…";
    }

    /**
     * Writes a meta element.
     *
     * @param head  the head
     * @param kind  {@code name} or {@code property}
     * @param name  the meta element's name
     * @param value its content
     */
    private static void meta(@NotNull final Html head, @NotNull final String kind, @NotNull final String name,
                             @NotNull final String value) {
        head.markup("<meta").attribute(kind, name).attribute("content", value).markup(">");
    }

    /**
     * Returns the address of a project's overview.
     *
     * @param project the project
     * @return the address
     */
    @NotNull
    private static String projectPath(@NotNull final Project project) {
        return new PublicRoute.ProjectPage(project.key()).path();
    }

    /**
     * Returns the address of a proposal.
     *
     * @param project the project
     * @param number  the proposal number
     * @return the address
     */
    @NotNull
    private static String proposalPath(@NotNull final Project project, final int number) {
        return new PublicRoute.ProposalPage(project.key(), number).path();
    }

    /**
     * Returns the address of a project's topics.
     *
     * @param project the project
     * @return the address
     */
    @NotNull
    private static String topicsPath(@NotNull final Project project) {
        return new PublicRoute.TopicsPage(project.key()).path();
    }

    /**
     * Returns the address of a topic.
     *
     * @param project the project
     * @param number  the discussion number
     * @return the address
     */
    @NotNull
    private static String topicPath(@NotNull final Project project, final int number) {
        return new PublicRoute.TopicPage(project.key(), number).path();
    }

    /**
     * The head and the content of a written page.
     *
     * @param head    the title and the meta elements
     * @param content the content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Written(@NotNull Html head, @NotNull Html content) {
    }

    /**
     * Which place of a project a page belongs to.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Place {

        /**
         * No place: the page of a missing address.
         */
        NONE,

        /**
         * The proposals.
         */
        PROPOSALS,

        /**
         * The discussions.
         */
        TOPICS
    }

    /**
     * A page before its frame.
     *
     * @param title       the document title
     * @param heading     the title a link preview shows
     * @param description the description a link preview shows
     * @param article     whether the page is one piece of writing rather than a list
     * @param project     the project
     * @param place       the place of the project the page belongs to
     * @param main        the content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Page(@NotNull String title, @NotNull String heading, @NotNull String description,
                        boolean article, @NotNull Project project, @NotNull Place place, @NotNull Html main) {
    }
}
