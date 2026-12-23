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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.serialization.JsonNodeReader;
import io.openepcis.constants.EPCISDocumentType;
import io.openepcis.constants.EPCISVersion;
import io.openepcis.validation.SchemaValidator;
import io.openepcis.validation.model.ValidationError;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static io.openepcis.constants.EPCISVersion.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Validates every document of openepcis-test-resources with each EPCIS version it is written for.
 * Documents in an Invalid folder must report errors, all others must report none.
 */
class AllDocumentsTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String RESOURCE_INDEX = "openepcis-test-resources.list";

    // Top level folder of the document -> versions it is validated with
    private static final Map<String, List<EPCISVersion>> VERSIONS_BY_FOLDER = Map.of(
            "1.2", List.of(VERSION_1_2_0),
            "2.0", List.of(VERSION_2_0_0, VERSION_2_0_1, VERSION_2_1_0),
            "2.1", List.of(VERSION_2_1_0));

    // Inputs for the converter, kept outside the Invalid folders although the XSD refuses them:
    // the fields are in the wrong order, or a 1.2 event has no EPCISDocument around it
    private static final Set<String> REFUSED_BY_XSD = Set.of(
            "1.2/EPCIS/XML/Capture/Documents/Jumbled_attributes_order.xml",
            "1.2/EPCIS/XML/Capture/Documents/Single_event.xml",
            "1.2/EPCIS/XML/Capture/Documents/Single_event_with_namespace.xml",
            "2.0/EPCIS/XML/Capture/Documents/JumbledFieldsOrder.xml",
            "2.0/EPCIS/XML/Query/JumbledFieldsOrder.xml");

    // Valid in 2.0, refused by the stricter 2.1 schemas
    private static final Set<String> REFUSED_BY_2_1 = Set.of(
            "2.0/EPCIS/JSON/Capture/Documents/AggregationEvent_with_persistentDisposition.json",
            "2.0/EPCIS/JSON/Capture/Documents/AggregationEvent_with_sensorData.json",
            "2.0/EPCIS/JSON/Capture/Documents/Combination_of_different_event.json",
            "2.0/EPCIS/JSON/Capture/Documents/SensorData_with_combined_events.json",
            "2.0/EPCIS/JSON/Query/Combination_of_different_event.json",
            "2.0/EPCIS/JSON/Query/Queries/SimpleEventQuery.json",
            "2.0/EPCIS/JSON/Query/SensorData_with_combined_events.json",
            "2.0/EPCIS/XML/Capture/Documents/AggregationEvent_with_persistentDisposition.xml",
            "2.0/EPCIS/XML/Query/Documents/QueryResultsDocument.xml");

    private final ObjectMapper mapper = new ObjectMapper();
    private final JsonSchemaFactory schemaFactory =
            JsonSchemaFactory.builder(JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7))
                    .jsonNodeReader(JsonNodeReader.builder().jsonMapper(mapper).build()).build();

    static Stream<Arguments> documentsWithVersion() throws IOException, URISyntaxException {
        return documents().stream()
                .flatMap(document -> versionsOf(document).stream().map(version -> Arguments.of(document, version)));
    }

    @ParameterizedTest(name = "[{1}] {0}")
    @MethodSource("documentsWithVersion")
    void validatesAsExpected(final String document, final EPCISVersion version) {
        final List<ValidationError> errors = validate(document, version).await().atMost(TIMEOUT);

        if (mustBeRefused(document, version)) {
            assertFalse(errors.isEmpty(), document + " passed, but errors were expected");
        } else {
            assertEquals(List.of(), errors, document);
        }
    }

    private static boolean mustBeRefused(final String document, final EPCISVersion version) {
        return document.contains("/Invalid/")
                || REFUSED_BY_XSD.contains(document)
                || version == VERSION_2_1_0 && REFUSED_BY_2_1.contains(document);
    }

    // All requests share the loaded schemas, so one document must never report the errors of another
    @Test
    void parallelRequestsReportTheirOwnErrors() throws IOException, URISyntaxException {
        final List<Arguments> requests = documentsWithVersion().toList();
        final List<Uni<List<ValidationError>>> validations = requests.stream()
                .map(request -> validate((String) request.get()[0], (EPCISVersion) request.get()[1]))
                .toList();

        // The result list keeps the order of the requests
        final List<List<ValidationError>> parallel = Uni.join().all(validations).usingConcurrencyOf(16).andFailFast()
                .await().atMost(TIMEOUT);

        for (int i = 0; i < requests.size(); i++) {
            assertEquals(validations.get(i).await().atMost(TIMEOUT), parallel.get(i), Arrays.toString(requests.get(i).get()));
        }
    }

    // A new validator per call, as the REST endpoint does. On a worker thread, else a timeout cannot end a validation that hangs.
    private Uni<List<ValidationError>> validate(final String document, final EPCISVersion version) {
        final String mediaType = document.endsWith(".xml") ? "application/xml" : "application/json";
        final EPCISDocumentType type = document.contains("/Query/") ? EPCISDocumentType.QUERY : EPCISDocumentType.CAPTURE;

        return Multi.createFrom().resource(
                        () -> getClass().getClassLoader().getResourceAsStream(document),
                        content -> new SchemaValidator(mapper, schemaFactory).validate(content, mediaType, type, version))
                .withFinalizer(AllDocumentsTest::close)
                .runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
                .collect().asList();
    }

    private static void close(final InputStream content) {
        try {
            content.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<EPCISVersion> versionsOf(final String document) {
        final String folder = document.substring(0, document.indexOf('/'));
        final List<EPCISVersion> versions = VERSIONS_BY_FOLDER.get(folder);
        assertNotNull(versions, "add the new folder to VERSIONS_BY_FOLDER: " + folder);
        return versions;
    }

    // Lists the files themselves, because the index leaves out the Invalid folders
    private static List<String> documents() throws IOException, URISyntaxException {
        final URI index = AllDocumentsTest.class.getClassLoader().getResource(RESOURCE_INDEX).toURI();

        // An IDE may resolve the module to a folder instead of the jar
        if (!"jar".equals(index.getScheme())) {
            return documentsBelow(Path.of(index).getParent());
        }
        try (FileSystem jar = FileSystems.newFileSystem(index, Map.of())) {
            return documentsBelow(jar.getPath("/"));
        }
    }

    private static List<String> documentsBelow(final Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.map(file -> root.relativize(file).toString().replace('\\', '/'))
                    .filter(name -> name.matches("\\d.*\\.(json|xml)"))
                    .sorted()
                    .toList();
        }
    }
}
