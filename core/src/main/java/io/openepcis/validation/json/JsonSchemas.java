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

import com.networknt.schema.SchemaLocation;

/**
 * The bundled JSON schemas of one EPCIS version. A new version needs one new entry here.
 */
public enum JsonSchemas {
    // Also used for 2.0.0, GS1 changed no rule between the two
    EPCIS_2_0("2_0_1", "modular-EPCIS-JSON-schema.json", "modified-query-schema.json"),
    EPCIS_2_1("2_1_0", "epcis-json-schema.json", "query-schema.json");

    // Switches on type: EPCISDocument, EPCISQueryDocument or a bare event
    final SchemaLocation document;

    // One event of an event list
    final SchemaLocation event;

    // GE_/LT_/EQ_ style query, not a document
    final SchemaLocation queryParameters;

    JsonSchemas(final String folder, final String documentSchema, final String querySchema) {
        final String path = "resource:/json-schema/" + folder + "/";
        this.document = SchemaLocation.of(path + documentSchema);
        this.event = SchemaLocation.of(path + "epcis-json-schema.json#/definitions/EPCIS-Document-Event");
        this.queryParameters = SchemaLocation.of(path + querySchema);
    }
}

