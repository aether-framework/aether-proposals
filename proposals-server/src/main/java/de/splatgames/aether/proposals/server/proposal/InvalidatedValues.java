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


package de.splatgames.aether.proposals.server.proposal;

import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.proposal.content.FieldValues;
import de.splatgames.aether.proposals.server.proposal.content.ProposalContent;
import de.splatgames.aether.proposals.server.proposal.content.TemplateMigration;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateStore;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;

/**
 * Finds the drafts whose header field values a new template version would refuse.
 *
 * <p>The class is thread-safe; its method runs in the caller's transaction, which holds the project's exclusive lock,
 * so no draft is saved while it looks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class InvalidatedValues {

    /**
     * Stores proposals.
     */
    @NotNull
    private final ProposalRepository proposals;

    /**
     * Stores template versions.
     */
    @NotNull
    private final TemplateStore templates;

    /**
     * Creates the component.
     *
     * @param proposals stores proposals
     * @param templates stores template versions
     * @throws NullPointerException if an argument is {@code null}
     */
    public InvalidatedValues(@NotNull final ProposalRepository proposals, @NotNull final TemplateStore templates) {
        this.proposals = Objects.requireNonNull(proposals, "proposals");
        this.templates = Objects.requireNonNull(templates, "templates");
    }

    /**
     * Brings every draft of a project to a new template version and returns those with a value the new version
     * refuses in one of the given fields.
     *
     * @param project the project, locked exclusively, still at the current version
     * @param next    the new version's definition
     * @param changes the new version's changes
     * @param fields  the keys of the fields to look at
     * @return the refused proposals and fields; empty lists if there are none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Found find(@NotNull final Project project,
                      @NotNull final TemplateDefinition next,
                      @NotNull final List<TemplateChange> changes,
                      @NotNull final Collection<String> fields) {
        Objects.requireNonNull(next, "next");
        if (fields.isEmpty()) {
            return new Found(List.of(), List.of());
        }
        final List<List<TemplateChange>> steps = new ArrayList<>(this.templates.steps(project.id(),
                project.templateVersion()));
        steps.add(List.copyOf(changes));
        final List<TemplateDefinition> targets = new ArrayList<>(this.templates.targets(project.id(),
                project.templateVersion()));
        targets.add(next);
        final TemplateMigration migration = new TemplateMigration(steps, targets);
        final List<String> numbers = new ArrayList<>();
        final Set<String> refused = new LinkedHashSet<>();
        for (final Proposal proposal : this.proposals.list(project.id(), Integer.MAX_VALUE)) {
            final ProposalContent draft = migration.migrate(proposal.draft(), proposal.draftTemplateVersion(),
                    migration.latest());
            final List<String> keys = FieldValues.refused(draft, next, fields);
            if (!keys.isEmpty()) {
                numbers.add(project.formatNumber(proposal.number()));
                refused.addAll(keys);
            }
        }
        return new Found(numbers.reversed(), List.copyOf(refused));
    }

    /**
     * The drafts a new template version would refuse.
     *
     * @param proposals the proposals by their display number, lowest first
     * @param fields    the fields that hold refused values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Found(@NotNull List<String> proposals, @NotNull List<String> fields) {

        /**
         * Copies the lists.
         *
         * @param proposals the proposals
         * @param fields    the fields
         * @throws NullPointerException if an argument is or holds {@code null}
         */
        public Found {
            proposals = List.copyOf(proposals);
            fields = List.copyOf(fields);
        }
    }
}
