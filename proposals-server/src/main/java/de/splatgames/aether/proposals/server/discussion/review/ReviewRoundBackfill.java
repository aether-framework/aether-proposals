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

package de.splatgames.aether.proposals.server.discussion.review;

import de.splatgames.aether.proposals.server.project.Project;
import de.splatgames.aether.proposals.server.project.ProjectRepository;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Gives every proposal that stands in review without a review round its round when the application is ready, and
 * closes the rounds of proposals that left review without closing them.
 *
 * <p>Rounds open and close with the state since this version; proposals that entered review before, by hand or by an
 * older import, stand in review without one. Each project is brought in step in its own transaction; a project that
 * fails is logged and tried again at the next start. Nothing is removed.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ReviewRoundBackfill {

    /**
     * How many projects are read at a time.
     */
    private static final int PAGE = 100;

    /**
     * Logs what was brought in step and what failed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ReviewRoundBackfill.class);

    /**
     * Reads the projects.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Brings the rounds of a project in step.
     */
    @NotNull
    private final ReviewService reviews;

    /**
     * Creates the component.
     *
     * @param projects reads the projects
     * @param reviews  brings the rounds of a project in step
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReviewRoundBackfill(@NotNull final ProjectRepository projects, @NotNull final ReviewService reviews) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.reviews = Objects.requireNonNull(reviews, "reviews");
    }

    /**
     * Brings the review rounds of every project in step with the states of its proposals.
     *
     * @return how many rounds were opened or closed
     */
    @EventListener(ApplicationReadyEvent.class)
    public int backfill() {
        int changed = 0;
        String after = null;
        while (true) {
            final List<Project> page = this.projects.page(after, PAGE);
            for (final Project project : page) {
                try {
                    changed += this.reviews.reconcile(project);
                } catch (final RuntimeException failure) {
                    LOG.warn("The review rounds of project {} could not be brought in step with its proposals' "
                            + "states; they are tried again at the next start", project.key(), failure);
                }
            }
            if (page.size() < PAGE) {
                break;
            }
            after = page.getLast().key();
        }
        if (changed > 0) {
            LOG.info("Opened or closed {} review rounds to match the proposals' states", changed);
        }
        return changed;
    }
}
