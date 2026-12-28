/*
 * Copyright 2022-2026 benelog GmbH & Co. KG
 *
 *     Licensed under the Apache License, Version 2.0 (the "License");
 *     you may not use this file except in compliance with the License.
 *     You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *     Unless required by applicable law or agreed to in writing, software
 *     distributed under the License is distributed on an "AS IS" BASIS,
 *     WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *     See the License for the specific language governing permissions and
 *     limitations under the License.
 */
package io.openepcis.validation.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.serialization.JsonNodeReader;
import io.openepcis.validation.SchemaValidator;
import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.Initialized;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;

@RegisterForReflection
@ApplicationScoped
public class SchemaValidatorProducer {

    @Inject
    ValidationConfig validationConfig;

    @Produces
    @RequestScoped
    public SchemaValidator schemaValidator(final JsonSchemaFactory factory) {
        return new SchemaValidator(mapper, factory, validationConfig.maxReportedErrors());
    }

    private final ObjectMapper mapper;

    public SchemaValidatorProducer(final ObjectMapper mapper) {
        this.mapper = mapper;
    }

    // One factory for the application, it holds the loaded JSON schemas
    @Produces
    @Singleton
    public JsonSchemaFactory jsonSchemaFactory() {
        return JsonSchemaFactory.builder(JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7))
                .jsonNodeReader(JsonNodeReader.builder().jsonMapper(mapper).build())
                .build();
    }
}
