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
package io.openepcis.validation.test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import io.openepcis.constants.EPCISDocumentType;
import io.openepcis.constants.EPCISVersion;
import io.openepcis.resources.util.Commons;
import io.openepcis.validation.SchemaValidator;
import io.openepcis.validation.model.ValidationError;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DocumentLimitsTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String LONG = "x".repeat(1_000_000);

    // A document must not be able to make the answer as large as itself
    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(delimiter = '|', value = {
            "application/json | {'type': 'ObjectEvent', 'bizStep': 'LONG'}",
            "application/json | {'type': 'ObjectEvent', 'LONG': 1}",
            "application/xml  | <ObjectEvent><eventTime>LONG</eventTime></ObjectEvent>"
    }, quoteCharacter = '`')
    void longValuesAreShortened(final String mediaType, final String document) {
        final List<ValidationError> errors = validate(mediaType, document.replace('\'', '"').replace("LONG", LONG));

        assertFalse(errors.isEmpty());
        assertTrue(errors.toString().length() < 50_000, "answer has " + errors.toString().length() + " characters");
    }

    // JSON fields have no fixed order, so the type may come after more events than the first look reads
    @Test
    void largeDocumentMayNameItsTypeLast() throws IOException {
        final ObjectNode document = document(500);
        document.set("type", document.remove("type"));

        assertEquals(List.of(), validate("application/json", document.toString()));
    }

    @ParameterizedTest(name = "{1} missing, {0} events")
    @CsvSource({"1, type", "500, type", "1, @context", "500, @context", "1, schemaVersion", "500, creationDate"})
    void missingFieldIsNamed(final int events, final String field) throws IOException {
        final ObjectNode document = document(events);
        document.remove(field);

        final List<ValidationError> errors = validate("application/json", document.toString());
        assertEquals(1, errors.size(), errors::toString);
        assertEquals(field, errors.getFirst().getField());
        assertEquals("The document could not be read. Check that the document has " + field + ".", errors.getFirst().getMessage());
    }

    // A valid document that repeats its first event
    private static ObjectNode document(final int events) throws IOException {
        try (InputStream content = Commons.getInputStream("2.0/EPCIS/JSON/Capture/Documents/AggregationEvent.json")) {
            final ObjectNode document = (ObjectNode) new ObjectMapper().readTree(content);
            final ArrayNode eventList = (ArrayNode) document.at("/epcisBody/eventList");
            final JsonNode event = eventList.get(0);
            eventList.removeAll();
            for (int i = 0; i < events; i++) {
                eventList.add(event);
            }
            return document;
        }
    }

    private static List<ValidationError> validate(final String mediaType, final String document) {
        return new SchemaValidator(new ObjectMapper(), JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7))
                .validate(new ByteArrayInputStream(document.getBytes(StandardCharsets.UTF_8)), mediaType, EPCISDocumentType.CAPTURE, EPCISVersion.VERSION_2_0_1)
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
                .collect().asList()
                .await().atMost(TIMEOUT);
    }
}
