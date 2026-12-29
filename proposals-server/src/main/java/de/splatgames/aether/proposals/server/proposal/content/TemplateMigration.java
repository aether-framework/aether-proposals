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


package de.splatgames.aether.proposals.server.proposal.content;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.TypeReference;
import de.splatgames.aether.datafixers.api.bootstrap.DataFixerBootstrap;
import de.splatgames.aether.datafixers.api.dynamic.Dynamic;
import de.splatgames.aether.datafixers.api.fix.DataFix;
import de.splatgames.aether.datafixers.api.fix.DataFixerContext;
import de.splatgames.aether.datafixers.api.fix.FixRegistrar;
import de.splatgames.aether.datafixers.api.schema.Schema;
import de.splatgames.aether.datafixers.api.schema.SchemaRegistry;
import de.splatgames.aether.datafixers.core.type.SimpleTypeRegistry;
import de.splatgames.aether.proposals.server.platform.data.StoredFormat;
import de.splatgames.aether.proposals.server.template.FieldDefinition;
import de.splatgames.aether.proposals.server.template.TemplateDefinition;
import de.splatgames.aether.proposals.server.template.change.ChangeKind;
import de.splatgames.aether.proposals.server.template.change.TemplateChange;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Brings a proposal text written for one version of its project's template to a later version, by the changes each
 * template version lists.
 *
 * <p>Every template version is a data version of Aether Datafixers (version 1 is the template's first version), and
 * every step from one version to the next is a data fix that applies that version's changes to the stored JSON:
 * <ul>
 *   <li>a renamed section or field moves its text to the new key; if the new key already holds text, the moved text
 *       goes to the retired part instead, so neither is lost;</li>
 *   <li>a retired section or field moves its text to the retired part under its old key ({@code key~2} and so on if
 *       that key is taken there); an empty text simply goes;</li>
 *   <li>a renamed group moves the proposal along; a retired group leaves the proposal without a group and adds the
 *       old key to the retired groups;</li>
 *   <li>a field whose type or choices changed under its key keeps every value its new definition accepts and moves
 *       every other value to the retired part, as a retired field does;</li>
 *   <li>a renamed state changes nothing in the text; the proposal's state moves where it is stored.</li>
 * </ul>
 * No step ever deletes a non-empty text.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemplateChange
 */
public final class TemplateMigration {

    /**
     * The type every step's fix is registered under.
     */
    @NotNull
    private static final String TYPE = "proposal-text";

    /**
     * The stored format whose versions are the template versions.
     */
    @NotNull
    private final StoredFormat format;

    /**
     * Creates the migration for a template's history.
     *
     * @param steps the changes of every version after the first, in version order: element 0 holds the changes from
     *              version 1 to 2; empty for a template that has only version 1
     * @throws NullPointerException if {@code steps} is {@code null} or holds {@code null}
     */
    public TemplateMigration(@NotNull final List<List<TemplateChange>> steps) {
        this(steps, List.of());
    }

    /**
     * Creates the migration for a template's history, with the definitions the steps lead to.
     *
     * @param steps   the changes of every version after the first, in version order: element 0 holds the changes
     *                from version 1 to 2
     * @param targets the definition of every version after the first, in the same order, element 0 being version
     *                2; may be empty if no step has a {@link ChangeKind#RETIRE_INVALID_VALUES} change, which needs
     *                the new definition of its field
     * @throws NullPointerException     if an argument is {@code null} or holds {@code null}
     * @throws IllegalArgumentException if a step needs its definition and {@code targets} does not hold it
     */
    public TemplateMigration(@NotNull final List<List<TemplateChange>> steps,
                             @NotNull final List<TemplateDefinition> targets) {
        final List<List<TemplateChange>> copy = steps.stream().map(List::copyOf).toList();
        final List<TemplateDefinition> definitions = List.copyOf(targets);
        for (int index = 0; index < copy.size(); index++) {
            if (needsTarget(copy.get(index)) && index >= definitions.size()) {
                throw new IllegalArgumentException("The step to template version " + (index + 2)
                        + " retires invalid values and needs that version's definition");
            }
        }
        this.format = new StoredFormat(TYPE, copy.size() + 1, new Steps(copy, definitions));
    }

    /**
     * Tells whether a step's changes need the definition it leads to.
     *
     * @param changes the changes of one step
     * @return {@code true} if one retires invalid values
     */
    public static boolean needsTarget(@NotNull final List<TemplateChange> changes) {
        return changes.stream().anyMatch(change -> change.kind() == ChangeKind.RETIRE_INVALID_VALUES);
    }

    /**
     * Returns the newest template version this migration knows.
     *
     * @return the version, at least 1
     */
    public int latest() {
        return this.format.current();
    }

    /**
     * Brings a text from the template version it was written for to a later one.
     *
     * @param content the text
     * @param from    the template version it was written for
     * @param to      the template version to bring it to, at least {@code from} and at most {@link #latest()}
     * @return the text for version {@code to}; {@code content} itself if the versions are equal
     * @throws NullPointerException     if {@code content} is {@code null}
     * @throws IllegalArgumentException if the versions are out of order or out of range
     */
    @NotNull
    public ProposalContent migrate(@NotNull final ProposalContent content, final int from, final int to) {
        Objects.requireNonNull(content, "content");
        if (from == to && from >= 1 && to <= this.latest()) {
            return content;
        }
        return ContentCodec.fromJson(this.format.upgrade(ContentCodec.toJson(content), from, to));
    }

    /**
     * Applies one template version's changes to a stored text.
     *
     * @param <T>     the representation of the text
     * @param text    the text as it was for the previous version
     * @param changes the changes, in order
     * @param target  the definition of the next version, or {@code null} if no change needs it
     * @return the text for the next version
     */
    @NotNull
    static <T> Dynamic<T> apply(@NotNull final Dynamic<T> text,
                                @NotNull final List<TemplateChange> changes,
                                @Nullable final TemplateDefinition target) {
        Dynamic<T> result = text;
        for (final TemplateChange change : changes) {
            result = switch (change.kind()) {
                case RENAME_SECTION -> rename(result, "sections", change.from(), Objects.requireNonNull(change.to()));
                case RETIRE_SECTION -> retire(result, "sections", change.from());
                case RENAME_FIELD -> rename(result, "fields", change.from(), Objects.requireNonNull(change.to()));
                case RETIRE_FIELD -> retire(result, "fields", change.from());
                case RETIRE_INVALID_VALUES -> retireInvalid(result, Objects.requireNonNull(target, "target")
                        .findField(change.from()).orElseThrow(() -> new IllegalStateException("The template "
                                + "version has no field " + change.from())));
                case RENAME_GROUP -> renameGroup(result, change.from(), Objects.requireNonNull(change.to()));
                case RETIRE_GROUP -> retireGroup(result, change.from());
                case RENAME_STATE -> result;
            };
        }
        return result;
    }

    /**
     * Moves a value to a new key, or to the retired part if the new key already holds text.
     *
     * @param <T>  the representation
     * @param text the text
     * @param part {@code sections} or {@code fields}
     * @param from the old key
     * @param to   the new key
     * @return the changed text
     */
    @NotNull
    private static <T> Dynamic<T> rename(@NotNull final Dynamic<T> text,
                                         @NotNull final String part,
                                         @NotNull final String from,
                                         @NotNull final String to) {
        final Optional<Dynamic<T>> values = text.getOptional(part);
        if (values.isEmpty() || !values.get().has(from)) {
            return text;
        }
        final Dynamic<T> moved = values.get().get(from);
        final Dynamic<T> without = values.get().remove(from);
        if (filled(without.getOptional(to))) {
            return retireValue(text.set(part, without), part, from, moved);
        }
        return text.set(part, without.set(to, moved));
    }

    /**
     * Moves a field's value to the retired part if its new definition refuses it.
     *
     * @param <T>   the representation
     * @param text  the text
     * @param field the field's new definition
     * @return the changed text, or {@code text} if the value fits or is blank
     */
    @NotNull
    private static <T> Dynamic<T> retireInvalid(@NotNull final Dynamic<T> text,
                                                @NotNull final FieldDefinition field) {
        final Optional<String> value = text.getOptional("fields").flatMap(values -> values.getOptional(field.key()))
                .filter(Dynamic::isString).flatMap(stored -> stored.asString().result());
        if (value.isEmpty() || value.get().isBlank() || ContentRules.fieldProblem(field, value.get()).isEmpty()) {
            return text;
        }
        return retire(text, "fields", field.key());
    }

    /**
     * Moves a value to the retired part.
     *
     * @param <T>  the representation
     * @param text the text
     * @param part {@code sections} or {@code fields}
     * @param from the key
     * @return the changed text
     */
    @NotNull
    private static <T> Dynamic<T> retire(@NotNull final Dynamic<T> text,
                                         @NotNull final String part,
                                         @NotNull final String from) {
        final Optional<Dynamic<T>> values = text.getOptional(part);
        if (values.isEmpty() || !values.get().has(from)) {
            return text;
        }
        return retireValue(text.set(part, values.get().remove(from)), part, from, values.get().get(from));
    }

    /**
     * Adds a value to the retired part under a free key.
     *
     * @param <T>   the representation
     * @param text  the text
     * @param part  {@code sections} or {@code fields}
     * @param key   the old key
     * @param value the value
     * @return the changed text
     */
    @NotNull
    private static <T> Dynamic<T> retireValue(@NotNull final Dynamic<T> text,
                                              @NotNull final String part,
                                              @NotNull final String key,
                                              @NotNull final Dynamic<T> value) {
        if (!filled(Optional.of(value))) {
            return text;
        }
        final Dynamic<T> retired = text.getOptional("retired").filter(Dynamic::isMap).orElse(text.emptyMap());
        final Dynamic<T> values = retired.getOptional(part).filter(Dynamic::isMap).orElse(text.emptyMap());
        String free = key;
        for (int number = 2; values.has(free); number++) {
            free = key + "~" + number;
        }
        return text.set("retired", retired.set(part, values.set(free, value)));
    }

    /**
     * Moves the proposal to a renamed group.
     *
     * @param <T>  the representation
     * @param text the text
     * @param from the old key
     * @param to   the new key
     * @return the changed text
     */
    @NotNull
    private static <T> Dynamic<T> renameGroup(@NotNull final Dynamic<T> text,
                                              @NotNull final String from,
                                              @NotNull final String to) {
        return isGroup(text, from) ? text.set("group", text.createString(to)) : text;
    }

    /**
     * Takes the proposal out of a retired group and remembers the group.
     *
     * @param <T>  the representation
     * @param text the text
     * @param from the retired key
     * @return the changed text
     */
    @NotNull
    private static <T> Dynamic<T> retireGroup(@NotNull final Dynamic<T> text, @NotNull final String from) {
        if (!isGroup(text, from)) {
            return text;
        }
        final Dynamic<T> retired = text.getOptional("retired").filter(Dynamic::isMap).orElse(text.emptyMap());
        final Stream<Dynamic<T>> before = retired.getOptional("groups").filter(Dynamic::isList)
                .flatMap(groups -> groups.asListStream().result()).orElse(Stream.empty());
        final List<Dynamic<T>> groups = Stream.concat(before, Stream.of(text.createString(from))).toList();
        return text.set("group", text.empty()).set("retired", retired.set("groups",
                text.createList(groups.stream())));
    }

    /**
     * Tells whether the proposal is in a group.
     *
     * @param <T>  the representation
     * @param text the text
     * @param key  the group key
     * @return {@code true} if the text's group is {@code key}
     */
    private static <T> boolean isGroup(@NotNull final Dynamic<T> text, @NotNull final String key) {
        return text.getOptional("group").filter(Dynamic::isString).flatMap(group -> group.asString().result())
                .filter(key::equals).isPresent();
    }

    /**
     * Tells whether a value holds text.
     *
     * @param <T>   the representation
     * @param value the value, or empty
     * @return {@code true} for a non-empty string
     */
    private static <T> boolean filled(@NotNull final Optional<Dynamic<T>> value) {
        return value.filter(Dynamic::isString).flatMap(text -> text.asString().result())
                .filter(text -> !text.isEmpty()).isPresent();
    }

    /**
     * The template versions as data versions, with one fix per step.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Steps implements DataFixerBootstrap {

        /**
         * The changes of every step, element 0 leading from version 1 to 2.
         */
        @NotNull
        @Unmodifiable
        private final List<List<TemplateChange>> steps;

        /**
         * The definitions the steps lead to, element 0 being version 2; may be shorter than the steps where no step
         * needs its definition.
         */
        @NotNull
        @Unmodifiable
        private final List<TemplateDefinition> targets;

        /**
         * Creates the bootstrap.
         *
         * @param steps   the changes of every step
         * @param targets the definitions the steps lead to
         */
        Steps(@NotNull final List<List<TemplateChange>> steps, @NotNull final List<TemplateDefinition> targets) {
            this.steps = steps;
            this.targets = targets;
        }

        /**
         * {@inheritDoc}
         *
         * @param schemas where the schemas go: one per template version
         */
        @Override
        public void registerSchemas(@NotNull final SchemaRegistry schemas) {
            for (int version = 1; version <= this.steps.size() + 1; version++) {
                schemas.register(new Schema(new DataVersion(version), new SimpleTypeRegistry()));
            }
        }

        /**
         * {@inheritDoc}
         *
         * @param fixes where the fixes go: one per step, also for a step without changes
         */
        @Override
        public void registerFixes(@NotNull final FixRegistrar fixes) {
            final TypeReference type = new TypeReference(TYPE);
            for (int index = 0; index < this.steps.size(); index++) {
                fixes.register(type, new Step(index + 1, this.steps.get(index),
                        index < this.targets.size() ? this.targets.get(index) : null));
            }
        }
    }

    /**
     * The fix from one template version to the next.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Step implements DataFix<Object> {

        /**
         * The version the fix starts from.
         */
        private final int from;

        /**
         * The changes of the next version.
         */
        @NotNull
        @Unmodifiable
        private final List<TemplateChange> changes;

        /**
         * The definition of the next version, or {@code null} if no change needs it.
         */
        @Nullable
        private final TemplateDefinition target;

        /**
         * Creates the fix.
         *
         * @param from    the version it starts from
         * @param changes the changes of the next version
         * @param target  the definition of the next version, or {@code null}
         */
        Step(final int from, @NotNull final List<TemplateChange> changes, @Nullable final TemplateDefinition target) {
            this.from = from;
            this.changes = changes;
            this.target = target;
        }

        /**
         * {@inheritDoc}
         *
         * @return for example {@code template-1-to-2}
         */
        @NotNull
        @Override
        public String name() {
            return "template-" + this.from + "-to-" + (this.from + 1);
        }

        /**
         * {@inheritDoc}
         *
         * @return the version the fix starts from
         */
        @NotNull
        @Override
        public DataVersion fromVersion() {
            return new DataVersion(this.from);
        }

        /**
         * {@inheritDoc}
         *
         * @return the next version
         */
        @NotNull
        @Override
        public DataVersion toVersion() {
            return new DataVersion(this.from + 1);
        }

        /**
         * {@inheritDoc}
         *
         * @param type    the type of the data
         * @param input   the text for the previous version
         * @param context the fixer's context
         * @return the text for the next version
         */
        @NotNull
        @Override
        public Dynamic<Object> apply(@NotNull final TypeReference type,
                                     @NotNull final Dynamic<Object> input,
                                     @NotNull final DataFixerContext context) {
            return TemplateMigration.apply(input, this.changes, this.target);
        }
    }
}
