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


package de.splatgames.aether.proposals.server.search.view;

import de.splatgames.aether.proposals.server.person.Actor;
import de.splatgames.aether.proposals.server.platform.web.ApiException;
import de.splatgames.aether.proposals.server.platform.web.ProblemType;
import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.access.ProposalAction;
import de.splatgames.aether.proposals.server.proposal.ProposalLookup;
import de.splatgames.aether.proposals.server.search.ProposalSearch;
import de.splatgames.aether.proposals.server.search.query.QueryParser;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saves, renames, changes, deletes and orders the views a person keeps in a project.
 *
 * <p>Only a signed-in reader of the project has views, and only they see theirs. A view's search is checked against
 * the project when it is saved, so a saved view never holds an unknown key; a later template may still make it name a
 * state that no longer exists, which the search then reports. Every change names the version it was based on and is
 * refused with {@code version-conflict} if the view changed since, so a change made in another tab is never
 * overwritten unseen. Numbers are never given twice in a project, so a link to a deleted view never opens another.
 *
 * <p>Thread-safe; the writes of one person in one project run one after the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SavedViews {

    /**
     * How many views a person may keep in a project.
     */
    public static final int MAX_VIEWS = 30;

    /**
     * The longest name.
     */
    public static final int NAME_LENGTH = 60;

    /**
     * Stores the views.
     */
    @NotNull
    private final SavedViewRepository views;

    /**
     * Checks that the person may read the project.
     */
    @NotNull
    private final ProposalLookup lookup;

    /**
     * Checks the searches.
     */
    @NotNull
    private final ProposalSearch search;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param views  stores the views
     * @param lookup checks that the person may read the project
     * @param search checks the searches
     * @param clock  tells the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public SavedViews(@NotNull final SavedViewRepository views,
                      @NotNull final ProposalLookup lookup,
                      @NotNull final ProposalSearch search,
                      @NotNull final Clock clock) {
        this.views = Objects.requireNonNull(views, "views");
        this.lookup = Objects.requireNonNull(lookup, "lookup");
        this.search = Objects.requireNonNull(search, "search");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Lists the person's views in a project in tab order.
     *
     * @param actor who asks
     * @param key   the project key
     * @return the views
     * @throws ApiException {@code 401} without a signed-in reader, {@code 404} if the project is missing or hidden
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<SavedView> list(@Nullable final Actor actor, @NotNull final String key) {
        final Actor person = ProposalLookup.signedIn(actor);
        final Project project = this.lookup.project(person, key, ProposalAction.READ);
        return this.views.list(project.id(), person.person().value());
    }

    /**
     * Saves a new view as the last tab.
     *
     * @param actor who saves
     * @param key   the project key
     * @param name  the name
     * @param query the search
     * @return the view
     * @throws ApiException {@code 401} without a signed-in reader, {@code 404} if the project is missing or hidden,
     *                      {@code 422} for an empty or too long name or a query too long, {@code 400} with type
     *                      {@code query-invalid} for a search the project refuses, {@code 409} with type
     *                      {@code view-name-taken} if the person has a view of that name, or with type
     *                      {@code view-limit-reached} at {@value #MAX_VIEWS} views
     */
    @NotNull
    @Transactional
    public SavedView create(@Nullable final Actor actor,
                            @NotNull final String key,
                            @Nullable final String name,
                            @Nullable final String query) {
        final Actor person = ProposalLookup.signedIn(actor);
        final Project project = this.lookup.project(person, key, ProposalAction.READ);
        final String clean = checkName(name);
        final String search = this.checkQuery(person, key, query);
        final UUID owner = person.person().value();
        this.views.lock(project.id(), owner);
        final List<SavedView> existing = this.views.list(project.id(), owner);
        this.refuseTaken(existing, clean, null);
        if (existing.size() >= MAX_VIEWS) {
            throw ApiException.conflict(ProblemType.VIEW_LIMIT_REACHED, "You keep " + MAX_VIEWS + " views in this "
                    + "project, the most allowed; delete one you no longer use first");
        }
        final int position = existing.stream().mapToInt(SavedView::position).max().orElse(-1) + 1;
        final Instant now = this.clock.instant();
        final SavedView view = new SavedView(this.views.nextNumber(project.id(), owner), clean, search, position, 1,
                now, now);
        this.views.insert(project.id(), owner, view);
        return view;
    }

    /**
     * Renames a view, changes its search, or both.
     *
     * @param actor   who changes
     * @param key     the project key
     * @param number  the view's number
     * @param name    the new name, or {@code null} to keep it
     * @param query   the new search, or {@code null} to keep it
     * @param version the version the change was based on
     * @return the changed view
     * @throws ApiException {@code 401} without a signed-in reader, {@code 404} if the project or the view is missing,
     *                      {@code 409} with type {@code version-conflict} if the view changed since, or with type
     *                      {@code view-name-taken}; {@code 422} and {@code 400} as for {@link #create}
     */
    @NotNull
    @Transactional
    public SavedView change(@Nullable final Actor actor,
                            @NotNull final String key,
                            final int number,
                            @Nullable final String name,
                            @Nullable final String query,
                            final long version) {
        final Actor person = ProposalLookup.signedIn(actor);
        final Project project = this.lookup.project(person, key, ProposalAction.READ);
        final String clean = name == null ? null : checkName(name);
        final String search = query == null ? null : this.checkQuery(person, key, query);
        final UUID owner = person.person().value();
        this.views.lock(project.id(), owner);
        final SavedView view = this.require(project.id(), owner, number);
        refuseStale(view, version);
        if (clean != null) {
            this.refuseTaken(this.views.list(project.id(), owner), clean, number);
        }
        if ((clean == null || clean.equals(view.name())) && (search == null || search.equals(view.query()))) {
            return view;
        }
        return this.views.update(project.id(), owner, number, clean == null ? view.name() : clean,
                search == null ? view.query() : search, this.clock.instant());
    }

    /**
     * Deletes a view.
     *
     * @param actor   who deletes
     * @param key     the project key
     * @param number  the view's number
     * @param version the version the person saw, or {@code null} to delete whatever it holds now
     * @throws ApiException {@code 401} without a signed-in reader, {@code 404} if the project or the view is missing,
     *                      {@code 409} with type {@code version-conflict} if the view changed since the version given
     */
    @Transactional
    public void delete(@Nullable final Actor actor,
                       @NotNull final String key,
                       final int number,
                       @Nullable final Long version) {
        final Actor person = ProposalLookup.signedIn(actor);
        final Project project = this.lookup.project(person, key, ProposalAction.READ);
        final UUID owner = person.person().value();
        this.views.lock(project.id(), owner);
        final SavedView view = this.require(project.id(), owner, number);
        if (version != null) {
            refuseStale(view, version);
        }
        this.views.delete(project.id(), owner, number);
    }

    /**
     * Puts the person's views in a new order.
     *
     * @param actor   who orders
     * @param key     the project key
     * @param numbers every view's number, in the new order
     * @return the views in the new order
     * @throws ApiException {@code 401} without a signed-in reader, {@code 404} if the project is missing or hidden,
     *                      {@code 409} with type {@code version-conflict} if the numbers are not exactly the person's
     *                      views now: one was added or deleted elsewhere since
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<SavedView> order(@Nullable final Actor actor,
                                 @NotNull final String key,
                                 @NotNull final List<Integer> numbers) {
        Objects.requireNonNull(numbers, "numbers");
        final Actor person = ProposalLookup.signedIn(actor);
        final Project project = this.lookup.project(person, key, ProposalAction.READ);
        final UUID owner = person.person().value();
        this.views.lock(project.id(), owner);
        final List<SavedView> existing = this.views.list(project.id(), owner);
        final Set<Integer> have = new HashSet<>();
        existing.forEach(view -> have.add(view.number()));
        final Set<Integer> given = new HashSet<>();
        for (final Integer number : numbers) {
            if (number == null || !given.add(number)) {
                throw ApiException.invalid("Name every view once");
            }
        }
        if (!given.equals(have)) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "Your views changed since you read them; "
                    + "read them again and order what is there now").with("views", existing);
        }
        for (int position = 0; position < numbers.size(); position++) {
            this.views.move(project.id(), owner, numbers.get(position), position);
        }
        return this.views.list(project.id(), owner);
    }

    /**
     * Finds a view or refuses.
     *
     * @param project the project
     * @param owner   the person
     * @param number  the view's number
     * @return the view
     * @throws ApiException {@code 404} if there is none
     */
    @NotNull
    private SavedView require(@NotNull final UUID project, @NotNull final UUID owner, final int number) {
        final Optional<SavedView> view = this.views.find(project, owner, number);
        return view.orElseThrow(() -> ApiException.notFound("You have no view " + number + " in this project"));
    }

    /**
     * Refuses a change based on an older version.
     *
     * @param view    the view now
     * @param version the version the change was based on
     * @throws ApiException {@code 409} with type {@code version-conflict} and the view now
     */
    private static void refuseStale(@NotNull final SavedView view, final long version) {
        if (view.version() != version) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The view changed since you read it (version "
                    + view.version() + ", not " + version + "); read it again first").with("view", view);
        }
    }

    /**
     * Refuses a name another view of the person has, ignoring case.
     *
     * @param existing the person's views
     * @param name     the name
     * @param self     the view being renamed, or {@code null} for a new one
     * @throws ApiException {@code 409} with type {@code view-name-taken}
     */
    private void refuseTaken(@NotNull final List<SavedView> existing,
                             @NotNull final String name,
                             @Nullable final Integer self) {
        final String lower = name.toLowerCase(Locale.ROOT);
        for (final SavedView view : existing) {
            if (view.name().toLowerCase(Locale.ROOT).equals(lower) && (self == null || view.number() != self)) {
                throw ApiException.conflict(ProblemType.VIEW_NAME_TAKEN, "You already have a view named "
                        + view.name() + "; choose another name").with("view", view.number());
            }
        }
    }

    /**
     * Checks a search.
     *
     * @param person who saves
     * @param key    the project key
     * @param query  the search
     * @return the search, trimmed
     * @throws ApiException {@code 422} for a missing or too long search, {@code 400} for one the project refuses
     */
    @NotNull
    private String checkQuery(@NotNull final Actor person, @NotNull final String key, @Nullable final String query) {
        if (query == null) {
            throw ApiException.invalid("A view needs a search");
        }
        final String clean = query.strip();
        if (clean.length() > QueryParser.MAX_LENGTH) {
            throw ApiException.invalid("A search is at most " + QueryParser.MAX_LENGTH + " characters long");
        }
        this.search.check(person, key, clean);
        return clean;
    }

    /**
     * Checks a name.
     *
     * @param name the name
     * @return the name, trimmed
     * @throws ApiException {@code 422} for a missing, empty, too long name or one with control characters
     */
    @NotNull
    static String checkName(@Nullable final String name) {
        final String clean = name == null ? "" : name.strip();
        if (clean.isEmpty()) {
            throw ApiException.invalid("A view needs a name");
        }
        if (clean.length() > NAME_LENGTH) {
            throw ApiException.invalid("A view's name is at most " + NAME_LENGTH + " characters long");
        }
        if (clean.codePoints().anyMatch(Character::isISOControl)) {
            throw ApiException.invalid("A view's name holds no control characters");
        }
        return clean;
    }
}
