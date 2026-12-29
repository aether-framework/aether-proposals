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

import de.splatgames.aether.proposals.server.identity.session.SecurityConfiguration;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/**
 * Hashes passwords in every test context with the server's formats but {@value #ITERATIONS} PBKDF2 iterations, so a
 * sign-in in a test takes a millisecond instead of a quarter second.
 *
 * <p>Registered in {@code META-INF/spring.factories}. The customizer is equal for every test class, so it does not
 * split the context cache: all server tests still share one context.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FastPasswordHashing implements ContextCustomizerFactory {

    /**
     * The PBKDF2 iterations of the test hashes.
     */
    static final int ITERATIONS = 1_000;

    /**
     * The name of the server's password encoder bean.
     */
    @NotNull
    private static final String BEAN = "passwordEncoder";

    /**
     * Creates the factory.
     */
    public FastPasswordHashing() {
        // Spring creates the instance; there is no state to initialize.
    }

    /**
     * Returns the customizer that swaps the encoder.
     *
     * @param testClass               the test class
     * @param configurationAttributes the context configuration
     * @return the customizer
     */
    @NotNull
    @Override
    public ContextCustomizer createContextCustomizer(@NotNull final Class<?> testClass,
            @NotNull final List<ContextConfigurationAttributes> configurationAttributes) {
        return new Customizer();
    }

    /**
     * Returns the test encoder.
     *
     * @return a delegating encoder with the server's format ids and a low work factor
     */
    @NotNull
    public static PasswordEncoder encoder() {
        return new DelegatingPasswordEncoder(SecurityConfiguration.PASSWORD_FORMAT, Map.of(
                SecurityConfiguration.PASSWORD_FORMAT, new Pbkdf2PasswordEncoder("", 16, ITERATIONS,
                        Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256),
                "bcrypt", new BCryptPasswordEncoder()));
    }

    /**
     * Adds the replacing post-processor to a context.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Customizer() implements ContextCustomizer {

        /**
         * Adds the post-processor.
         *
         * @param context      the context
         * @param mergedConfig the configuration
         */
        @Override
        public void customizeContext(@NotNull final ConfigurableApplicationContext context,
                @NotNull final MergedContextConfiguration mergedConfig) {
            context.getBeanFactory().addBeanPostProcessor(new Replacement());
        }
    }

    /**
     * Replaces the password encoder bean.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Replacement implements BeanPostProcessor {

        /**
         * Creates the post-processor.
         */
        Replacement() {
            // There is no state to initialize.
        }

        /**
         * Returns the test encoder in place of the server's.
         *
         * @param bean     the bean
         * @param beanName its name
         * @return the test encoder, or the bean unchanged
         */
        @Nullable
        @Override
        public Object postProcessAfterInitialization(@NotNull final Object bean, @NotNull final String beanName) {
            return BEAN.equals(beanName) && bean instanceof PasswordEncoder ? encoder() : bean;
        }
    }
}
