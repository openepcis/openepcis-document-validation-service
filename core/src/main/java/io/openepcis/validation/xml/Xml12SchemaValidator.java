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

import io.openepcis.validation.config.ValidationDefaults;

public class Xml12SchemaValidator extends AbstractXmlSchemaValidator {


    public Xml12SchemaValidator() {
        // keep the existing callers and tests unchanged
        this(ValidationDefaults.MAX_REPORTED_ERRORS); // keeps existing callers and tests unchanged
    }


    public Xml12SchemaValidator(final int maxReportedErrors) {
        super("xsd/1_2_0", "EPCglobal-epcis-1_2.xsd", "EPCglobal-epcis-query-1_2.xsd", maxReportedErrors);
    }
}
