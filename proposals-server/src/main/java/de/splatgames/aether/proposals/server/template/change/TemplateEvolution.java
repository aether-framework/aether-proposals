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


package de.splatgames.aether.proposals.server.template.change;

import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.FieldType;
import de.splatgames.aether.proposals.server.template.GroupDefinition;
import de.splatgames.aether.proposals.server.template.SectionDefinition;
import de.splatgames.aether.proposals.server.template.StateDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that the next version of a template follows from the previous one by the changes its owner names, so that no
 * text, field value, group or state disappears silently.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A rename names a key the previous version has and the next one does not, and a key the next version has and
 *       the previous one does not; no two changes start from or lead to the same key.</li>
 *   <li>A retirement names a key the previous version has and the next one does not.</li>
 *   <li>Every section, header field and group of the previous version that the next one lacks is renamed or
 *       retired. A state it lacks is either renamed or reported in {@link EvolutionCheck#droppedStates()}.</li>
 *   <li>A header field kept under its key whose new definition may refuse stored values (see {@link #narrows}) is
 *       reported in {@link EvolutionCheck#narrowedFields()} unless a {@link ChangeKind#RETIRE_INVALID_VALUES} change
 *       names it; such a change names a field both versions have and the new one narrows.</li>
 *   <li>At most {@value #CHANGES} changes per version.</li>
 * </ul>
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateChange
 */
public final class TemplateEvolution {

    /**
     * The most changes one version may list.
     */
    public static final int CHANGES = 200;

    /**
     * Not to be created: the class has only static methods.
     */
    private TemplateEvolution() {
        throw new AssertionError("No instances");
    }

    /**
     * Checks a step from one template version to the next.
     *
     * @param previous the current version
     * @param next     the version that is to follow it; assumed valid by itself
     * @param changes  the changes the owner names, in order
     * @return the problems and the effect on states
     * @throws NullPointerException if an argument is {@code null} or {@code changes} holds {@code null}
     */
    @NotNull
    public static EvolutionCheck check(@NotNull final TemplateDefinition previous,
                                       @NotNull final TemplateDefinition next,
                                       @NotNull final List<TemplateChange> changes) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(next, "next");
        final List<String> problems = new ArrayList<>();
        if (changes.size() > CHANGES) {
            problems.add("A template version lists at most " + CHANGES + " changes, not " + changes.size());
        }
        final Map<String, Set<String>> before = keys(previous);
        final Map<String, Set<String>> after = keys(next);
        final Set<String> fromSeen = new HashSet<>();
        final Set<String> toSeen = new HashSet<>();
        final Map<String, String> stateRenames = new LinkedHashMap<>();
        for (final TemplateChange change : changes) {
            Objects.requireNonNull(change, "change");
            final String part = part(change.kind());
            final String label = "The change " + change.kind().name().toLowerCase(Locale.ROOT)
                    .replace('_', '-') + " of " + change.from();
            if (!fromSeen.add(part + ":" + change.from())) {
                problems.add(label + " is listed twice; a key can be changed once per version");
            }
            if (change.kind() == ChangeKind.RETIRE_INVALID_VALUES) {
                retyped(previous, next, change, label).ifPresent(problems::add);
                continue;
            }
            if (!before.get(part).contains(change.from())) {
                problems.add(label + " names a " + singular(part) + " the current version does not have");
            } else if (after.get(part).contains(change.from())) {
                problems.add(label + " names a " + singular(part) + " the new version still has");
            }
            if (change.kind().renames()) {
                final String to = change.to();
                if (to == null) {
                    problems.add(label + " needs the new key");
                    continue;
                }
                if (!toSeen.add(part + ":" + to)) {
                    problems.add(label + " leads to " + to + ", which another change leads to as well");
                }
                if (!after.get(part).contains(to)) {
                    problems.add(label + " leads to " + to + ", which the new version does not have");
                } else if (before.get(part).contains(to)) {
                    problems.add(label + " leads to " + to + ", which the current version already has");
                }
                if (part.equals("states")) {
                    stateRenames.put(change.from(), to);
                }
            } else if (change.to() != null) {
                problems.add(label + " retires a key, so it takes no new key");
            }
        }
        final Set<String> dropped = new LinkedHashSet<>();
        for (final Map.Entry<String, Set<String>> entry : before.entrySet()) {
            final String part = entry.getKey();
            for (final String key : entry.getValue()) {
                if (after.get(part).contains(key) || fromSeen.contains(part + ":" + key)) {
                    continue;
                }
                if (part.equals("states")) {
                    dropped.add(key);
                } else {
                    problems.add("The " + singular(part) + " " + key + " is missing from the new version; rename "
                            + "or retire it, so what proposals hold in it is kept");
                }
            }
        }
        final Set<String> narrowed = new LinkedHashSet<>();
        for (final FieldDefinition field : next.fields()) {
            if (!fromSeen.contains("fields:" + field.key())) {
                previous.findField(field.key()).filter(old -> narrows(old, field))
                        .ifPresent(old -> narrowed.add(field.key()));
            }
        }
        return new EvolutionCheck(problems, stateRenames, dropped, narrowed);
    }

    /**
     * Checks a change that retires the values a field's new definition no longer accepts.
     *
     * @param previous the current version
     * @param next     the new version
     * @param change   the change
     * @param label    how sentences name the change
     * @return the problem, empty if the change fits
     */
    @NotNull
    private static Optional<String> retyped(@NotNull final TemplateDefinition previous,
                                            @NotNull final TemplateDefinition next,
                                            @NotNull final TemplateChange change,
                                            @NotNull final String label) {
        if (change.to() != null) {
            return Optional.of(label + " keeps the key, so it takes no new key");
        }
        final Optional<FieldDefinition> old = previous.findField(change.from());
        final Optional<FieldDefinition> field = next.findField(change.from());
        if (old.isEmpty() || field.isEmpty()) {
            return Optional.of(label + " names a header field that both versions must have");
        }
        if (!narrows(old.get(), field.get())) {
            return Optional.of(label + " names a header field whose new definition accepts every value the old one "
                    + "did");
        }
        return Optional.empty();
    }

    /**
     * Tells whether a field's new definition may refuse a value the old one accepted: its type changed to anything
     * but free text, or it lost a choice.
     *
     * @param old   the field in the current version
     * @param field the field in the new version
     * @return {@code true} if stored values may no longer fit
     */
    public static boolean narrows(@NotNull final FieldDefinition old, @NotNull final FieldDefinition field) {
        if (field.type() == FieldType.TEXT) {
            return false;
        }
        if (old.type() != field.type()) {
            return true;
        }
        return field.type() == FieldType.CHOICE && !field.choices().containsAll(old.choices());
    }

    /**
     * Returns the keys of a template by part.
     *
     * @param template the template
     * @return the keys of its sections, fields, groups and states, in template order
     */
    @NotNull
    private static Map<String, Set<String>> keys(@NotNull final TemplateDefinition template) {
        final Map<String, Set<String>> keys = new LinkedHashMap<>();
        keys.put("sections", collect(template.sections().stream().map(SectionDefinition::key).toList()));
        keys.put("fields", collect(template.fields().stream().map(FieldDefinition::key).toList()));
        keys.put("groups", collect(template.groups().stream().map(GroupDefinition::key).toList()));
        keys.put("states", collect(template.states().stream().map(StateDefinition::key).toList()));
        return keys;
    }

    /**
     * Returns keys as an ordered set.
     *
     * @param keys the keys
     * @return the set
     */
    @NotNull
    private static Set<String> collect(@NotNull final List<String> keys) {
        return new LinkedHashSet<>(keys);
    }

    /**
     * Returns the part of a template a change applies to.
     *
     * @param kind the kind of change
     * @return {@code sections}, {@code fields}, {@code groups} or {@code states}
     */
    @NotNull
    static String part(@NotNull final ChangeKind kind) {
        return switch (kind) {
            case RENAME_SECTION, RETIRE_SECTION -> "sections";
            case RENAME_FIELD, RETIRE_FIELD, RETIRE_INVALID_VALUES -> "fields";
            case RENAME_GROUP, RETIRE_GROUP -> "groups";
            case RENAME_STATE -> "states";
        };
    }

    /**
     * Returns the singular of a part, for sentences.
     *
     * @param part the part
     * @return for example {@code header field}
     */
    @NotNull
    private static String singular(@NotNull final String part) {
        return switch (part) {
            case "sections" -> "section";
            case "fields" -> "header field";
            case "groups" -> "group";
            default -> "state";
        };
    }
}
