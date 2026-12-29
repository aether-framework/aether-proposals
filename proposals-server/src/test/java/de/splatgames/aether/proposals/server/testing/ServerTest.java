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

package de.splatgames.aether.proposals.server.testing;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestExecutionListeners;

/**
 * Starts the whole server on a random loopback port with a fresh PostgreSQL database of its own.
 *
 * <p>This is the one test context configuration of the server: every class that carries it, and adds no other
 * context setting, shares one started server per test JVM. A test class that needs other properties or beans
 * starts a second server, which costs a few seconds in every test JVM that runs it; prefer a test that works with the
 * shared one. The server's secret key is the fixed {@link TestSecretKey#VALUE}. Where the build has no PostgreSQL
 * binaries for the platform, the class is skipped with the reason.
 *
 * <p>The server accepts sign-in providers on loopback addresses (the fake
 * provider of the tests runs there), and has the beans of {@link TestBeans}: a clock tests can move and a mailer that
 * records what it would send. The time budgets of code highlighting are far beyond what a loaded machine needs, so
 * that what a test reads never depends on how busy the machine is. Every test method starts with a fresh sign-in
 * throttle ({@link FreshThrottle}), because all tests share the one loopback address.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "proposals.secret-key=" + TestSecretKey.VALUE,
        "proposals.setup.token=" + ApiClient.SETUP_TOKEN,
        "proposals.providers.allow-loopback=true",
        "proposals.highlight.block-budget=10m",
        "proposals.highlight.text-budget=10m",
        "proposals.highlight.check-block-budget=10m",
        "proposals.highlight.check-text-budget=10m"})
@ContextConfiguration(initializers = WithPostgres.class)
@Import(TestBeans.class)
@TestExecutionListeners(listeners = FreshThrottle.class,
        mergeMode = TestExecutionListeners.MergeMode.MERGE_WITH_DEFAULTS)
@EnabledIf(value = "de.splatgames.aether.proposals.server.testing.TestPostgres#available",
        disabledReason = "the build has no PostgreSQL binaries for this platform")
public @interface ServerTest {
}
