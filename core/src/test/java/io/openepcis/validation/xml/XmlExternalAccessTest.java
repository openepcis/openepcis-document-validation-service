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
package io.openepcis.validation.xml;

import io.openepcis.validation.exception.SchemaValidationException;
import io.smallrye.mutiny.infrastructure.Infrastructure;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;

class XmlExternalAccessTest {
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final String SECRET = "content-of-a-server-file";

    @TempDir
    Path folder;

    // A full document goes straight to the XSD validator, a single event is read by EventModifier first
    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "EPCISDocument, "
                    + "<e:EPCISDocument xmlns:e='urn:epcglobal:epcis:xsd:2' creationDate='2026-01-01T00:00:00Z' schemaVersion='2.0'>"
                    + "<EPCISBody><EventList><ObjectEvent><eventTime>&file;</eventTime></ObjectEvent></EventList></EPCISBody></e:EPCISDocument>",
            "ObjectEvent, <ObjectEvent><eventTime>&file;</eventTime></ObjectEvent>"
    })
    void documentCannotReadServerFiles(final String root, final String content) throws IOException {
        final Path file = Files.writeString(folder.resolve("server.txt"), SECRET);
        final String xml = "<!DOCTYPE %s [<!ENTITY file SYSTEM \"%s\">]>%s".formatted(root, file.toUri(), content);

        assertFalse(answerFor(xml).contains(SECRET));
    }

    private static String answerFor(final String xml) {
        try {
            return new Xml20SchemaValidator()
                    .validateAgainstCaptureSchema(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
                    .runSubscriptionOn(Infrastructure.getDefaultWorkerPool())
                    .collect().asList()
                    .await().atMost(TIMEOUT).toString();
        } catch (SchemaValidationException refused) {
            return refused.getMessage();
        }
    }
}
