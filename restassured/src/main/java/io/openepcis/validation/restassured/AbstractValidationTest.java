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
package io.openepcis.validation.restassured;

import io.openepcis.constants.EPCIS;
import io.openepcis.constants.EPCISVersion;
import io.openepcis.resources.util.Commons;
import io.restassured.RestAssured;
import io.restassured.http.ContentType;
import io.restassured.response.Response;
import jakarta.ws.rs.core.MediaType;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public abstract class AbstractValidationTest {

    protected abstract String url();

    // Invalid input content type
    @Test
    public void invalidContentTypeTest() {
        Stream.of(ContentType.JSON, ContentType.XML)
                .forEach(
                        accept -> {
                            final Response response =
                                    RestAssured.given()
                                            .contentType(ContentType.TEXT)
                                            .accept(accept)
                                            .body(
                                                    Commons.getInputStream(
                                                            "2.0/EPCIS/XML/Capture/Documents/AggregationEvent.xml"))
                                            .when()
                                            .post(url());

                            assertEquals(415, response.getStatusCode());

                            // test for strings in JSON only
                            if (ContentType.JSON.equals(accept)) {
                                assertEquals("epcisException:UnsupportedMediaTypeException", response.jsonPath().get("type"));
                                assertEquals(
                                        "The content-type header value did not match the value in @Consumes",
                                        response.jsonPath().get("detail"));
                            }
                        });
    }

    @Test
    public void validJSONCaptureDocumentTest() {
        final Response response =
                RestAssured.given()
                        .contentType(ContentType.JSON)
                        .accept(ContentType.JSON)
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("2.0/EPCIS/JSON/Capture/Documents/AggregationEvent.json"))
                        .when()
                        .post(url());
        assertEquals(200, response.getStatusCode());
    }

    @Test
    public void validXMLCaptureDocumentTest() throws Exception {
        final Response response =
                RestAssured.given()
                        .contentType(MediaType.APPLICATION_XML)
                        .accept(ContentType.JSON)
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(
                                IOUtils.toString(
                                        Commons.getInputStream("2.0/EPCIS/XML/Capture/Documents/AssociationEvent.xml"),
                                        StandardCharsets.UTF_8))
                        .when()
                        .post(url());
        assertEquals(200, response.getStatusCode());
    }

    @Test
    public void xmlAcceptsVersion201Test() {
        // 2.0.1 must behave exactly like 2.0.0: GS1 changed no schema rule between them
        final Response response =
                RestAssured.given()
                        .contentType(MediaType.APPLICATION_XML)
                        .accept(ContentType.JSON)
                        .header("GS1-EPCIS-Version", "2.0.1")
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("2.0/EPCIS/XML/Capture/Documents/AssociationEvent.xml"))
                        .when()
                        .post(url());
        assertEquals(200, response.getStatusCode());
    }

    // The front ends load the schemas from the packaged jar, the core tests only from a folder
    @Test
    public void xmlAcceptsVersion210Test() throws Exception {
        final String document = IOUtils.toString(Commons.getInputStream("2.0/EPCIS/XML/Capture/Documents/AssociationEvent.xml"), StandardCharsets.UTF_8);
        assertEquals(200, post(ContentType.XML, "2.1.0", document).getStatusCode());
    }

    @Test
    public void xmlStillAcceptsVersion200Test() {
        // the old value stays valid, so the new default does not break existing callers
        final Response response =
                RestAssured.given()
                        .contentType(MediaType.APPLICATION_XML)
                        .accept(ContentType.JSON)
                        .header("GS1-EPCIS-Version", "2.0.0")
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("2.0/EPCIS/XML/Capture/Documents/AssociationEvent.xml"))
                        .when()
                        .post(url());
        assertEquals(200, response.getStatusCode());
    }

    @Test
    public void xmlAcceptsVersion12Test() {
        // 1.2 keeps working; only XML has a 1.2 XSD set bundled
        final Response response =
                RestAssured.given()
                        .contentType(MediaType.APPLICATION_XML)
                        .accept(ContentType.JSON)
                        .header("GS1-EPCIS-Version", "1.2.0")
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("1.2/EPCIS/XML/Capture/Documents/AggregationEvent.xml"))
                        .when()
                        .post(url());
        assertEquals(200, response.getStatusCode());
    }

    @Test
    public void jsonAcceptsVersion201Test() {
        final Response response =
                RestAssured.given()
                        .contentType(ContentType.JSON)
                        .accept(ContentType.JSON)
                        .header("GS1-EPCIS-Version", "2.0.1")
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("2.0/EPCIS/JSON/Capture/Documents/AggregationEvent.json"))
                        .when()
                        .post(url());
        assertEquals(200, response.getStatusCode());
    }

    @Test
    public void missingVersionHeaderUsesDefaultTest() {
        // no header at all still validates, and the answer names the version that was used
        final Response response =
                RestAssured.given()
                        .contentType(MediaType.APPLICATION_XML)
                        .accept(ContentType.JSON)
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("2.0/EPCIS/XML/Capture/Documents/AssociationEvent.xml"))
                        .when()
                        .post(url());
        assertEquals(200, response.getStatusCode());
        assertEquals(EPCISVersion.DEFAULT.getVersion(), response.getHeader("GS1-EPCIS-Version"));
    }

    @Test
    public void answerWithErrorsNamesTheVersionTest() {
        final Response response = post(ContentType.JSON, "2.0.0", "{}");
        assertEquals(400, response.getStatusCode());
        assertEquals("2.0.0", response.getHeader("GS1-EPCIS-Version"));
    }

    @Test
    public void brokenDocumentIsReportedWithItsLineTest() {
        final Response json = post(ContentType.JSON, "2.0.1", "{\n\"type\": \"ObjectEvent\"\n\"action\": \"ADD\"}");
        assertEquals(400, json.getStatusCode());
        assertEquals(3, json.jsonPath().getInt("[0].line"));

        final Response xml = post(ContentType.XML, "2.0.1", "<a>\n</b>");
        assertEquals(400, xml.getStatusCode());
        assertTrue(xml.jsonPath().getList("line").contains(2));
    }

    @Test
    public void externalDtdIsRefusedTest() {
        assertEquals(400, post(ContentType.XML, "2.0.1", "<!DOCTYPE a SYSTEM \"http://localhost/a.dtd\"><a/>").getStatusCode());
    }

    // The value also holds a control character, which JSON allows and XML does not
    @Test
    public void errorsAreReturnedAsXmlWhenAskedTest() {
        final Response response =
                RestAssured.given()
                        .contentType(ContentType.JSON)
                        .accept(MediaType.APPLICATION_XML)
                        .body("{\"type\": \"ObjectEvent\", \"action\": \"\u00fc\\u0001\"}")
                        .when()
                        .post(url());
        assertEquals(400, response.getStatusCode());
        assertTrue(response.getContentType().startsWith(MediaType.APPLICATION_XML));
        assertTrue(response.xmlPath().getList("ValidationResult.errors.ValidationError.value").contains("\u00fc\uFFFD"));
    }

    @Test
    public void jsonRejectsVersion12Test() {
        // EPCIS 1.2 has no JSON binding, so this must be refused, never checked against the 2.0 schema
        final Response response =
                RestAssured.given()
                        .contentType(ContentType.JSON)
                        .accept(ContentType.JSON)
                        .header("GS1-EPCIS-Version", "1.2.0")
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("2.0/EPCIS/JSON/Capture/Documents/AggregationEvent.json"))
                        .when()
                        .post(url());
        assertEquals(415, response.getStatusCode());
    }

    @Test
    public void unknownVersionIsRejectedTest() {
        // a typo must not fall back to 2.0.0 silently; the header really does pick the schema
        final Response response =
                RestAssured.given()
                        .contentType(MediaType.APPLICATION_XML)
                        .accept(ContentType.JSON)
                        .header("GS1-EPCIS-Version", "9.9.9")
                        .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                        .body(Commons.getInputStream("2.0/EPCIS/XML/Capture/Documents/AssociationEvent.xml"))
                        .when()
                        .post(url());
        assertEquals(415, response.getStatusCode());
    }

    @Test
    public void headerSelectsVersion210Test() {
        // masterDataAvailableFor is new in 2.1, so the same document is refused by 2.0.1
        assertEquals(200, statusOfDocumentWithMasterDataAvailableFor("2.1.0"));
        assertEquals(400, statusOfDocumentWithMasterDataAvailableFor("2.0.1"));
    }

    private int statusOfDocumentWithMasterDataAvailableFor(final String version) {
        return RestAssured.given()
                .contentType(ContentType.JSON)
                .accept(ContentType.JSON)
                .header("GS1-EPCIS-Version", version)
                .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                .body(Commons.getInputStream("2.1/EPCIS/JSON/Capture/Documents/ObjectEvent_with_masterDataAvailableFor.json"))
                .when()
                .post(url())
                .getStatusCode();
    }

    private Response post(final ContentType contentType, final String version, final String body) {
        return RestAssured.given()
                .contentType(contentType)
                .accept(ContentType.JSON)
                .header("GS1-EPCIS-Version", version)
                .queryParam("epcisDocumentSchema", EPCIS.CAPTURE)
                .body(body)
                .when()
                .post(url());
    }
}
