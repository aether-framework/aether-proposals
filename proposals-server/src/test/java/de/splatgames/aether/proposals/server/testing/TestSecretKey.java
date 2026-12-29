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

/**
 * The fixed, public secret key of the tests, so that what one test encrypts another can read, and so that no test
 * depends on a random key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestSecretKey {

    /**
     * The key: the 32 bytes of {@code "fixed fake key of the tests only"} in Base64. Never use it outside tests.
     */
    public static final String VALUE = "Zml4ZWQgZmFrZSBrZXkgb2YgdGhlIHRlc3RzIG9ubHk=";

    /**
     * Not instantiable.
     */
    private TestSecretKey() {
    }
}
