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


package de.splatgames.aether.proposals.server.proposal.diff;

import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;

/**
 * Compares two versions of a proposal that are written for the same template version.
 *
 * <p>Versions written for different template versions are first brought to the newer one by the proposal text's
 * template migration; this class then sees two texts of one shape. It compares the title, the group and every header
 * field (only differing values are listed), every section of the template (all are listed, changed or not, in
 * template order) and the retired texts (only differing ones are listed).
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextDiffer
 */
public final class ProposalDiffer {

    /**
     * Not to be created: the class has only static methods.
     */
    private ProposalDiffer() {
        throw new AssertionError("No instances");
    }

    /**
     * Compares two versions.
     *
     * @param template the template version both texts are written for
     * @param from     the number of the older version
     * @param before   the older text
     * @param to       the number of the newer version
     * @param after    the newer text
     * @return the differences
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ProposalDiff diff(@NotNull final TemplateDefinition template,
                                    final int from,
                                    @NotNull final ProposalContent before,
                                    final int to,
                                    @NotNull final ProposalContent after) {
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        final List<FieldDiff> header = new ArrayList<>();
        field(header, "title", "Title", before.title(), after.title());
        field(header, "group", "Group", Objects.toString(before.group(), ""), Objects.toString(after.group(), ""));
        for (final FieldDefinition field : template.fields()) {
            field(header, field.key(), field.name(), before.field(field.key()), after.field(field.key()));
        }
        final List<SectionDiff> sections = new ArrayList<>();
        for (final SectionDefinition section : template.sections()) {
            sections.add(section(section.key(), section.title(), before.section(section.key()),
                    after.section(section.key())));
        }
        final List<SectionDiff> retired = new ArrayList<>();
        final TreeSet<String> keys = new TreeSet<>(before.retired().sections().keySet());
        keys.addAll(after.retired().sections().keySet());
        for (final String key : keys) {
            final SectionDiff diff = section(key, key, before.retired().sections().getOrDefault(key, ""),
                    after.retired().sections().getOrDefault(key, ""));
            if (diff.status() != ChangeStatus.UNCHANGED) {
                retired.add(diff);
            }
        }
        final TreeSet<String> fieldKeys = new TreeSet<>(before.retired().fields().keySet());
        fieldKeys.addAll(after.retired().fields().keySet());
        for (final String key : fieldKeys) {
            field(header, "retired:" + key, key, before.retired().fields().getOrDefault(key, ""),
                    after.retired().fields().getOrDefault(key, ""));
        }
        return new ProposalDiff(from, to, header, sections, retired);
    }

    /**
     * Compares one section.
     *
     * @param key    the key
     * @param title  the title
     * @param before the older text
     * @param after  the newer text
     * @return the section's differences
     */
    @NotNull
    private static SectionDiff section(@NotNull final String key,
                                       @NotNull final String title,
                                       @NotNull final String before,
                                       @NotNull final String after) {
        final ChangeStatus status;
        if (before.equals(after)) {
            status = ChangeStatus.UNCHANGED;
        } else if (before.isEmpty()) {
            status = ChangeStatus.ADDED;
        } else if (after.isEmpty()) {
            status = ChangeStatus.REMOVED;
        } else {
            status = ChangeStatus.CHANGED;
        }
        return new SectionDiff(key, title, status, TextDiffer.diff(before, after));
    }

    /**
     * Adds a header value if it differs.
     *
     * @param header where differences go
     * @param key    the key
     * @param name   the label
     * @param before the older value
     * @param after  the newer value
     */
    private static void field(@NotNull final List<FieldDiff> header,
                              @NotNull final String key,
                              @NotNull final String name,
                              @NotNull final String before,
                              @NotNull final String after) {
        if (!before.equals(after)) {
            header.add(new FieldDiff(key, name, before, after));
        }
    }
}
