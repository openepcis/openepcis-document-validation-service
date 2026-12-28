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
package io.openepcis.validation.json;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertSame;

class JsonSchemaCacheTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7);

    static Stream<SchemaLocation> schemas() {
        return Stream.of(JsonSchemas.values())
                .flatMap(schemas -> Stream.of(schemas.document, schemas.event, schemas.queryParameters));
    }

    // A new validator per request must get the schema that was already compiled
    @ParameterizedTest(name = "{0}")
    @MethodSource("schemas")
    void newValidatorsShareOneCompiledSchema(final SchemaLocation location) {
        assertSame(new JsonSchemaValidator(mapper, factory).schema(location), new JsonSchemaValidator(mapper, factory).schema(location));
    }
}
