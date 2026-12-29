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

package de.splatgames.aether.proposals.server.platform.mail;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The settings of the mail outbox, {@code proposals.mail.*} in {@code application.properties} or the environment
 * ({@code PROPOSALS_MAIL_LEASE=5m}). The mail server itself is set by Spring's {@code spring.mail.*}; its password
 * comes from the environment and never stands in a file of the repository.
 *
 * <p>Retries: a mail the mail server does not take now is tried again after {@code firstRetry}, and each further wait
 * is {@code retryGrowth} times the one before, until {@code maxTries} tries were made or the mail's lifetime is over.
 *
 * <h2>Thread safety</h2>
 * Immutable.
 *
 * @param from           who the mails come from, such as {@code Aether Proposals <proposals@example.org>}; empty
 *                       means the SMTP user name. Required as soon as a mail server is set.
 * @param poll           how often the server looks for mails that are due again
 * @param lease          how long a mail belongs to the sender that took it; longer than {@code tryTimeout}, or two
 *                       senders could send the same mail
 * @param tryTimeout     the longest one try may take, whatever the mail server does
 * @param maxTries       how many tries a mail gets before it is marked failed, at least 1
 * @param firstRetry     the wait after the first failed try
 * @param retryGrowth    how many times longer each wait is than the one before, at least 1
 * @param workers        how many mails are on their way at the same time, 1 to 64
 * @param lifetime       how long a mail is worth sending when its sender does not say
 * @param retention      how long finished mails stay listed, without their text, before they are deleted
 * @param digestInterval how old the oldest waiting notification of a recipient must be before their digest goes out
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ConfigurationProperties("proposals.mail")
public record MailSettings(@NotNull String from,
                           @NotNull Duration poll,
                           @NotNull Duration lease,
                           @NotNull Duration tryTimeout,
                           int maxTries,
                           @NotNull Duration firstRetry,
                           int retryGrowth,
                           int workers,
                           @NotNull Duration lifetime,
                           @NotNull Duration retention,
                           @NotNull Duration digestInterval) {

    /**
     * Checks the settings, so a wrong one stops the start instead of losing or doubling mails later.
     *
     * @param from           who the mails come from, such as {@code Aether Proposals <proposals@example.org>}; empty
     *                       means the SMTP user name. Required as soon as a mail server is set.
     * @param poll           how often the server looks for mails that are due again
     * @param lease          how long a mail belongs to the sender that took it; longer than {@code tryTimeout}, or two
     *                       senders could send the same mail
     * @param tryTimeout     the longest one try may take, whatever the mail server does
     * @param maxTries       how many tries a mail gets before it is marked failed, at least 1
     * @param firstRetry     the wait after the first failed try
     * @param retryGrowth    how many times longer each wait is than the one before, at least 1
     * @param workers        how many mails are on their way at the same time, 1 to 64
     * @param lifetime       how long a mail is worth sending when its sender does not say
     * @param retention      how long finished mails stay listed, without their text, before they are deleted
     * @param digestInterval how old the oldest waiting notification of a recipient must be before their digest goes out
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if a duration is not positive, a number is out of its range, or the lease is
     *                                  not longer than one try
     */
    public MailSettings {
        Objects.requireNonNull(from, "from");
        positive(poll, "poll");
        positive(lease, "lease");
        positive(tryTimeout, "try-timeout");
        positive(firstRetry, "first-retry");
        positive(lifetime, "lifetime");
        positive(retention, "retention");
        positive(digestInterval, "digest-interval");
        if (lease.compareTo(tryTimeout) <= 0) {
            throw new IllegalArgumentException("proposals.mail.lease (" + lease + ") must be longer than "
                    + "proposals.mail.try-timeout (" + tryTimeout + "), or two senders may send the same mail");
        }
        if (maxTries < 1) {
            throw new IllegalArgumentException("proposals.mail.max-tries must be at least 1");
        }
        if (retryGrowth < 1) {
            throw new IllegalArgumentException("proposals.mail.retry-growth must be at least 1");
        }
        if (workers < 1 || workers > 64) {
            throw new IllegalArgumentException("proposals.mail.workers must be between 1 and 64");
        }
    }

    /**
     * Returns the wait before the next try of a mail that failed.
     *
     * @param tries how many tries the mail had, at least 1
     * @return {@code firstRetry} times {@code retryGrowth} to the power of {@code tries - 1}, capped at one day
     * @throws IllegalArgumentException if {@code tries} is less than 1
     */
    @NotNull
    public Duration retryDelay(final int tries) {
        if (tries < 1) {
            throw new IllegalArgumentException("tries must be at least 1");
        }
        final Duration cap = Duration.ofDays(1);
        Duration delay = this.firstRetry;
        for (int step = 1; step < tries && delay.compareTo(cap) < 0; step++) {
            delay = delay.multipliedBy(this.retryGrowth);
        }
        return delay.compareTo(cap) > 0 ? cap : delay;
    }

    /**
     * Checks that a duration is positive.
     *
     * @param value the duration
     * @param name  its setting, for the message
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if it is zero or negative
     */
    private static void positive(@NotNull final Duration value, @NotNull final String name) {
        Objects.requireNonNull(value, name);
        if (value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException("proposals.mail." + name + " must be positive");
        }
    }
}
