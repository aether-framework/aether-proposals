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


package de.splatgames.aether.proposals.server.agent.mcp;

import io.swagger.v3.oas.annotations.media.Schema;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Derives the JSON schema of a tool argument from its Java type and its OpenAPI annotations.
 *
 * <p>Records become objects whose properties are their components, described by the components' {@link Schema}
 * annotations; a component marked {@link Schema.RequiredMode#REQUIRED} is listed as required. Enums list the values
 * they are written as. A type the schema cannot describe more closely, such as a free JSON value or a type that refers
 * to itself, is left open, so the tool still accepts what the endpoint accepts and the endpoint decides.
 *
 * <p>Thread safety: stateless apart from the mapper, which is thread-safe; safe for concurrent use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ToolSchemas {

    /**
     * Writes enum constants as their JSON values.
     */
    @NotNull
    private final JsonMapper json;

    /**
     * Creates the deriver.
     *
     * @param json writes enum constants as their JSON values
     * @throws NullPointerException if {@code json} is {@code null}
     */
    ToolSchemas(@NotNull final JsonMapper json) {
        this.json = Objects.requireNonNull(json, "json");
    }

    /**
     * Returns the schema of a type.
     *
     * @param type   the type
     * @param schema the type's OpenAPI annotation where it is used, or {@code null}
     * @return the schema, a mutable map
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    Map<String, Object> of(@NotNull final Type type, @Nullable final Schema schema) {
        final Map<String, Object> result = this.of(Objects.requireNonNull(type, "type"), new HashSet<>());
        describe(result, schema);
        return result;
    }

    /**
     * Returns the schema of a type, leaving open a record already being described.
     *
     * @param type   the type
     * @param inside the records being described
     * @return the schema
     */
    @NotNull
    private Map<String, Object> of(@NotNull final Type type, @NotNull final Set<Class<?>> inside) {
        if (type instanceof final ParameterizedType parameterized) {
            final Class<?> raw = (Class<?>) parameterized.getRawType();
            final Type[] arguments = parameterized.getActualTypeArguments();
            if (Collection.class.isAssignableFrom(raw)) {
                return array(this.of(arguments[0], inside));
            }
            if (Map.class.isAssignableFrom(raw)) {
                final Map<String, Object> map = typed("object");
                map.put("additionalProperties", this.of(arguments[1], inside));
                return map;
            }
            if (Optional.class.equals(raw)) {
                return this.of(arguments[0], inside);
            }
            return this.of(raw, inside);
        }
        if (type instanceof final WildcardType wildcard) {
            return this.of(wildcard.getUpperBounds()[0], inside);
        }
        if (type instanceof final GenericArrayType array) {
            return array(this.of(array.getGenericComponentType(), inside));
        }
        if (!(type instanceof final Class<?> clazz)) {
            return new LinkedHashMap<>();
        }
        return this.ofClass(clazz, inside);
    }

    /**
     * Returns the schema of a class.
     *
     * @param clazz  the class
     * @param inside the records being described
     * @return the schema
     */
    @NotNull
    private Map<String, Object> ofClass(@NotNull final Class<?> clazz, @NotNull final Set<Class<?>> inside) {
        if (clazz == String.class || clazz == CharSequence.class || clazz == char.class || clazz == Character.class) {
            return typed("string");
        }
        if (clazz == boolean.class || clazz == Boolean.class) {
            return typed("boolean");
        }
        if (clazz == int.class || clazz == Integer.class || clazz == long.class || clazz == Long.class
                || clazz == short.class || clazz == Short.class || clazz == BigInteger.class) {
            return typed("integer");
        }
        if (clazz == double.class || clazz == Double.class || clazz == float.class || clazz == Float.class
                || clazz == BigDecimal.class) {
            return typed("number");
        }
        if (clazz == byte[].class) {
            final Map<String, Object> bytes = typed("string");
            bytes.put("contentEncoding", "base64");
            return bytes;
        }
        if (clazz == UUID.class) {
            return formatted("uuid");
        }
        if (clazz == Instant.class || clazz == OffsetDateTime.class) {
            return formatted("date-time");
        }
        if (clazz == LocalDate.class) {
            return formatted("date");
        }
        if (clazz == Duration.class) {
            return formatted("duration");
        }
        if (clazz.isArray()) {
            return array(this.of(clazz.getComponentType(), inside));
        }
        if (clazz.isEnum()) {
            final Map<String, Object> constants = typed("string");
            constants.put("enum", Arrays.stream(clazz.getEnumConstants())
                    .map(constant -> this.json.valueToTree(constant).asString()).toList());
            return constants;
        }
        if (clazz.isRecord() && inside.add(clazz)) {
            try {
                return this.record(clazz, inside);
            } finally {
                inside.remove(clazz);
            }
        }
        if (JsonNode.class.isAssignableFrom(clazz) || clazz == Object.class) {
            return new LinkedHashMap<>();
        }
        return typed("object");
    }

    /**
     * Returns the schema of a record.
     *
     * @param clazz  the record class
     * @param inside the records being described
     * @return the schema
     */
    @NotNull
    private Map<String, Object> record(@NotNull final Class<?> clazz, @NotNull final Set<Class<?>> inside) {
        final Map<String, Object> object = typed("object");
        final Map<String, Object> properties = new LinkedHashMap<>();
        final List<String> required = new ArrayList<>();
        for (final RecordComponent component : clazz.getRecordComponents()) {
            final Schema schema = schemaOf(clazz, component);
            final Map<String, Object> property;
            if (schema != null && schema.implementation() != Void.class) {
                property = this.of(schema.implementation(), inside);
            } else {
                property = this.of(component.getGenericType(), inside);
            }
            describe(property, schema);
            properties.put(component.getName(), property);
            if (schema != null && schema.requiredMode() == Schema.RequiredMode.REQUIRED) {
                required.add(component.getName());
            }
        }
        object.put("properties", properties);
        if (!required.isEmpty()) {
            object.put("required", required);
        }
        final Schema own = clazz.getAnnotation(Schema.class);
        if (own != null && !own.description().isBlank()) {
            object.put("description", own.description());
        }
        return object;
    }

    /**
     * Finds the OpenAPI annotation of a record component, on its accessor or on its field.
     *
     * @param clazz     the record class
     * @param component the component
     * @return the annotation, or {@code null} if it has none
     */
    @Nullable
    private static Schema schemaOf(@NotNull final Class<?> clazz, @NotNull final RecordComponent component) {
        final Schema onAccessor = component.getAccessor().getAnnotation(Schema.class);
        if (onAccessor != null) {
            return onAccessor;
        }
        try {
            final AnnotatedElement field = clazz.getDeclaredField(component.getName());
            return field.getAnnotation(Schema.class);
        } catch (final NoSuchFieldException absent) {
            return null;
        }
    }

    /**
     * Adds the description, example, format and allowed values of an OpenAPI annotation to a schema.
     *
     * @param target the schema
     * @param schema the annotation, or {@code null}
     */
    static void describe(@NotNull final Map<String, Object> target, @Nullable final Schema schema) {
        if (schema == null) {
            return;
        }
        if (!schema.description().isBlank()) {
            target.put("description", schema.description());
        }
        if (!schema.example().isBlank()) {
            target.put("examples", List.of(schema.example()));
        }
        if (!schema.format().isBlank() && !"binary".equals(schema.format())) {
            target.put("format", schema.format());
        }
        if (schema.allowableValues().length > 0 && !target.containsKey("enum")) {
            target.put("enum", List.of(schema.allowableValues()));
        }
    }

    /**
     * Returns a schema of one JSON type.
     *
     * @param type the JSON type
     * @return the schema
     */
    @NotNull
    static Map<String, Object> typed(@NotNull final String type) {
        final Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", type);
        return schema;
    }

    /**
     * Returns a string schema with a format.
     *
     * @param format the format
     * @return the schema
     */
    @NotNull
    private static Map<String, Object> formatted(@NotNull final String format) {
        final Map<String, Object> schema = typed("string");
        schema.put("format", format);
        return schema;
    }

    /**
     * Returns an array schema.
     *
     * @param items the schema of the items
     * @return the schema
     */
    @NotNull
    private static Map<String, Object> array(@NotNull final Map<String, Object> items) {
        final Map<String, Object> schema = typed("array");
        schema.put("items", items);
        return schema;
    }
}
