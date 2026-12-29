/*
 * Copyright 2019 VicTools.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.github.victools.jsonschema.generator.impl.module;

import com.fasterxml.classmate.ResolvedType;
import com.github.victools.jsonschema.generator.CustomDefinition;
import com.github.victools.jsonschema.generator.CustomDefinitionProviderV2;
import com.github.victools.jsonschema.generator.MemberScope;
import com.github.victools.jsonschema.generator.Module;
import com.github.victools.jsonschema.generator.SchemaGenerationContext;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfig;
import com.github.victools.jsonschema.generator.SchemaGeneratorConfigBuilder;
import com.github.victools.jsonschema.generator.SchemaKeyword;
import com.github.victools.jsonschema.generator.TypeScope;
import java.lang.reflect.Type;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import tools.jackson.databind.node.ObjectNode;

/**
 * Default module being included for the {@code Option.ADDITIONAL_FIXED_TYPES}.
 */
public class SimpleTypeModule implements Module {

    /**
     * Factory method: creating an instance of the {@link SimpleTypeModule} containing mappings for various primitive types and their non-primitive
     * counter parts (e.g. {@code boolean} and {@code Boolean}).
     *
     * @return created module instance
     * @see #forPrimitiveAndAdditionalTypes()
     */
    public static SimpleTypeModule forPrimitiveTypes() {
        SimpleTypeModule module = new SimpleTypeModule();

        module.withEmptySchema(Object.class);

        Stream.of(String.class, Character.class, char.class, CharSequence.class, Byte.class, byte.class)
                .forEach(module::withStringType);

        Stream.of(Boolean.class, boolean.class)
                .forEach(module::withBooleanType);

        Stream.of(Integer.class, int.class)
                .forEach(javaType -> module.withIntegerType(javaType, "int32"));
        Stream.of(Long.class, long.class)
                .forEach(javaType -> module.withIntegerType(javaType, "int64"));
        Stream.of(Short.class, short.class)
                .forEach(module::withIntegerType);

        Stream.of(Double.class, double.class)
                .forEach(javaType -> module.withNumberType(javaType, "double"));
        Stream.of(Float.class, float.class)
                .forEach(javaType -> module.withNumberType(javaType, "float"));

        return module;
    }

    /**
     * Factory method: creating an instance of the {@link SimpleTypeModule} containing mappings for various primitive types and their non-primitive
     * counterparts (e.g. {@code boolean} and {@code Boolean}) as well as other classes that are normally serialised in a JSON as non-objects, e.g.
     * <br>{@code BigDecimal}, {@code BigInteger}, {@code UUID}, {@code LocalDate}, {@code LocalDateTime}, and a number of other date-time types.
     *
     * @return created module instance
     * @see #forPrimitiveTypes()
     */
    public static SimpleTypeModule forPrimitiveAndAdditionalTypes() {
        SimpleTypeModule module = SimpleTypeModule.forPrimitiveTypes();

        /*
         * LocalDateTime does not fit the definition of "date-time" (a timestamp with time zone)
         * as per RFC3339: https://datatracker.ietf.org/doc/html/rfc3339#section-5.6
         * See also: https://json-schema.org/draft/2020-12/draft-bhutton-json-schema-validation-00#rfc.section.7.3.1
         */
        module.withStringType(java.time.LocalDateTime.class);

        module.withStandardStringType(java.time.LocalDate.class, "date");
        Stream.of(java.time.ZonedDateTime.class, java.time.OffsetDateTime.class, java.time.Instant.class,
                java.util.Date.class, java.util.Calendar.class)
                .forEach(javaType -> module.withStandardStringType(javaType, "date-time"));
        /*
         * LocalTime does not fit the definition of "time" (a time with time zone offset) as per RFC3339:
         * https://datatracker.ietf.org/doc/html/rfc3339#section-5.6
         */
        module.withStringType(java.time.LocalTime.class);
        module.withStandardStringType(java.time.OffsetTime.class, "time");
        /*
         * Duration and Period values may be negative ("PT-1M", "P-1D", "P1Y-2M") and a Duration may have fractional
         * seconds ("PT0.5S"), neither of which fits the definition of "duration" as per RFC3339 Appendix A:
         * https://datatracker.ietf.org/doc/html/rfc3339#appendix-A
         */
        module.withStringType(java.time.Duration.class);
        module.withStringType(java.time.Period.class);
        module.withStandardStringType(java.util.UUID.class, "uuid");
        /*
         * A URI may be a relative reference ("a/b", "#fragment"), which fits "uri-reference" but not "uri" as per RFC3986:
         * https://datatracker.ietf.org/doc/html/rfc3986#section-4.1
         */
        module.withStandardStringType(java.net.URI.class, "uri-reference");
        module.withStringType(java.time.ZoneId.class);
        module.withStringType(java.time.YearMonth.class);
        module.withIntegerType(java.math.BigInteger.class);

        Stream.of(java.math.BigDecimal.class, Number.class)
                .forEach(module::withNumberType);

        return module;
    }

    private final Map<Class<?>, SchemaKeyword> fixedJsonSchemaTypes = new HashMap<>();
    private final Set<Class<?>> typesWithStandardFormats = new HashSet<>();
    private final Map<Class<?>, String> formatValues = new HashMap<>();

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute.
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @param jsonSchemaTypeValue "type" attribute value to set or {@link SchemaKeyword#TAG_TYPE_NULL} to indicate empty schema being desired
     * @param openApiFormat optional {@link SchemaKeyword#TAG_FORMAT} value to set if the respective Option is enabled
     * @return this module instance (for chaining)
     */
    private SimpleTypeModule with(Class<?> javaType, SchemaKeyword jsonSchemaTypeValue, String openApiFormat) {
        this.fixedJsonSchemaTypes.put(javaType, jsonSchemaTypeValue);
        if (openApiFormat != null) {
            this.formatValues.put(javaType, openApiFormat);
        }
        return this;
    }

    /**
     * Add the given mapping for a (simple) java class that should be represented by an empty schema.
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withEmptySchema(Class<?> javaType) {
        return this.with(javaType, SchemaKeyword.TAG_TYPE_NULL, null);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute: "{@link SchemaKeyword#TAG_TYPE_OBJECT}".
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @return this module instance (for chaining)
     * @deprecated rather use {@link SimpleTypeModule#withEmptySchema(Class)} instead to really allow any value
     */
    @Deprecated
    public final SimpleTypeModule withObjectType(Class<?> javaType) {
        return this.with(javaType, SchemaKeyword.TAG_TYPE_OBJECT, null);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute: "{@link SchemaKeyword#TAG_TYPE_STRING}".
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withStringType(Class<?> javaType) {
        return this.withStringType(javaType, null);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute: "{@link SchemaKeyword#TAG_TYPE_STRING}".
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @param openApiFormat optional {@link SchemaKeyword#TAG_FORMAT} value, to set if respective Option is enabled
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withStringType(Class<?> javaType, String openApiFormat) {
        return this.with(javaType, SchemaKeyword.TAG_TYPE_STRING, openApiFormat);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute: "{@link SchemaKeyword#TAG_TYPE_STRING}".
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @param standardFormat optional {@link SchemaKeyword#TAG_FORMAT} value, to set if one of the respective Options is enabled
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withStandardStringType(Class<?> javaType, final String standardFormat) {
        this.typesWithStandardFormats.add(javaType);
        return this.withStringType(javaType, standardFormat);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute: "{@link SchemaKeyword#TAG_TYPE_BOOLEAN}".
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withBooleanType(Class<?> javaType) {
        return this.with(javaType, SchemaKeyword.TAG_TYPE_BOOLEAN, null);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute: "{@link SchemaKeyword#TAG_TYPE_INTEGER}".
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withIntegerType(Class<?> javaType) {
        return this.withIntegerType(javaType, null);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute: "{@link SchemaKeyword#TAG_TYPE_INTEGER}".
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @param openApiFormat optional {@link SchemaKeyword#TAG_FORMAT} value, to set if respective Option is enabled
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withIntegerType(Class<?> javaType, String openApiFormat) {
        return this.with(javaType, SchemaKeyword.TAG_TYPE_INTEGER, openApiFormat);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute {@link SchemaKeyword#TAG_TYPE_NUMBER}.
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withNumberType(Class<?> javaType) {
        return this.withNumberType(javaType, null);
    }

    /**
     * Add the given mapping for a (simple) java class to its JSON schema equivalent "type" attribute {@link SchemaKeyword#TAG_TYPE_NUMBER}.
     *
     * @param javaType java class to map to a fixed JSON schema definition
     * @param openApiFormat optional {@link SchemaKeyword#TAG_FORMAT} value, to set if respective Option is enabled
     * @return this module instance (for chaining)
     */
    public final SimpleTypeModule withNumberType(Class<?> javaType, String openApiFormat) {
        return this.with(javaType, SchemaKeyword.TAG_TYPE_NUMBER, openApiFormat);
    }

    /**
     * Determine whether a given type is nullable - returning false if the type refers to a primitive type.
     *
     * @param fieldOrMethod reference to the method/field (which is being ignored here)
     * @return false if type is a primitive, otherwise null
     */
    private Boolean isNullableType(MemberScope<?, ?> fieldOrMethod) {
        // no need to resolve the JavaType, as generics cannot contain primitive types
        return fieldOrMethod.getType().isPrimitive() ? Boolean.FALSE : null;
    }

    @Override
    public void applyToConfigBuilder(SchemaGeneratorConfigBuilder builder) {
        builder.forFields()
                .withNullableCheck(this::isNullableType);
        builder.forMethods()
                .withNullableCheck(this::isNullableType);
        builder.forTypesInGeneral()
                .withAdditionalPropertiesResolver(this::resolveAdditionalProperties)
                .withPatternPropertiesResolver(this::resolvePatternProperties)
                .withCustomDefinitionProvider(new SimpleTypeDefinitionProvider());
    }

    /**
     * Specifically omit the "additionalProperties" keyword for non-object types.
     *
     * @param scope the scope to check for fixed non-object types
     * @return either {@code Object.class} to cause omission of the "additionalProperties" keyword or null to leave it up to following configurations
     */
    private Type resolveAdditionalProperties(TypeScope scope) {
        if (this.shouldHaveEmptySchema(scope)) {
            // indicate no specific additionalProperties type - thereby causing it to be omitted from the generated schema
            return Object.class;
        }
        return null;
    }

    /**
     * Specifically omit the "patternProperties" keyword for non-object types.
     *
     * @param scope the scope to check for fixed non-object types
     * @return either an empty map to cause omission of the "patternProperties" keyword or null to leave it up to following configurations
     */
    private Map<String, Type> resolvePatternProperties(TypeScope scope) {
        if (this.shouldHaveEmptySchema(scope)) {
            // indicate no specific patternProperties - thereby causing it to be omitted from the generated schema
            return Collections.emptyMap();
        }
        return null;
    }

    private boolean shouldHaveEmptySchema(TypeScope scope) {
        return scope.getType() == null
                || SchemaKeyword.TAG_TYPE_NULL == this.fixedJsonSchemaTypes.get(scope.getType().getErasedType());
    }

    /**
     * Implementation of the {@link CustomDefinitionProviderV2} interface for applying fixed schema definitions for simple java types.
     */
    private final class SimpleTypeDefinitionProvider implements CustomDefinitionProviderV2 {

        @Override
        public CustomDefinition provideCustomSchemaDefinition(ResolvedType javaType, SchemaGenerationContext context) {
            if (!javaType.getTypeParameters().isEmpty()) {
                return null;
            }
            SchemaKeyword jsonSchemaTypeValue = SimpleTypeModule.this.fixedJsonSchemaTypes.get(javaType.getErasedType());
            if (jsonSchemaTypeValue == null) {
                return null;
            }
            // create fixed JSON schema definition, containing only the corresponding "type" attribute
            ObjectNode customSchema = context.getGeneratorConfig().createObjectNode();
            if (jsonSchemaTypeValue != SchemaKeyword.TAG_TYPE_NULL) {
                customSchema.put(context.getKeyword(SchemaKeyword.TAG_TYPE), context.getKeyword(jsonSchemaTypeValue));
            }
            if (this.shouldAddFormatTag(javaType, context.getGeneratorConfig())) {
                String formatValue = SimpleTypeModule.this.formatValues.get(javaType.getErasedType());
                if (formatValue != null) {
                    customSchema.put(context.getKeyword(SchemaKeyword.TAG_FORMAT), formatValue);
                }
            }
            return new CustomDefinition(customSchema, CustomDefinition.DefinitionType.INLINE, CustomDefinition.AttributeInclusion.YES);
        }

        private boolean shouldAddFormatTag(final ResolvedType javaType, final SchemaGeneratorConfig config) {
            // either OpenAPI extra formats or standard-formats that are registered
            return config.shouldIncludeExtraOpenApiFormatValues()
                    || (config.shouldIncludeStandardFormatValues()
                        && SimpleTypeModule.this.typesWithStandardFormats.contains(javaType.getErasedType()));
        }
    }
}
