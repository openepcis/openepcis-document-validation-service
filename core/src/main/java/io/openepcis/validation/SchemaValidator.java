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
package io.openepcis.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import io.openepcis.constants.EPCIS;
import io.openepcis.constants.EPCISDocumentType;
import io.openepcis.constants.EPCISVersion;
import io.openepcis.validation.config.ValidationDefaults;
import io.openepcis.validation.exception.UnsupportedEPCISVersionException;
import io.openepcis.validation.json.JsonSchemaValidator;
import io.openepcis.validation.json.JsonSchemas;
import io.openepcis.validation.model.ValidationError;
import io.openepcis.validation.xml.Xml12SchemaValidator;
import io.openepcis.validation.xml.Xml20SchemaValidator;
import io.openepcis.validation.xml.Xml21SchemaValidator;
import io.smallrye.mutiny.Multi;

import java.io.InputStream;
import java.util.Locale;
import java.util.Optional;

public class SchemaValidator {

    private final ObjectMapper mapper;
    private final JsonSchemaFactory factory;
    // same limit for XML and JSON, so the two front ends behave alike
    private final int maxReportedErrors;

    public SchemaValidator(final ObjectMapper mapper, final JsonSchemaFactory factory) {
        this(mapper, factory, ValidationDefaults.MAX_REPORTED_ERRORS);
    }

    public SchemaValidator(final ObjectMapper mapper, final JsonSchemaFactory factory, final int maxReportedErrors) {
        this.mapper = mapper;
        this.factory = factory;
        this.maxReportedErrors = maxReportedErrors;
    }

    /**
     * Method that accepts the EPCIS XML or JSON document/event and checks if it adheres to respective schema or not.
     *
     * @param epcisInputData      input EPCIS document/event that needs to be validated against schema.
     * @param mediaType           format type of the input document: application/xml, application/json, pplication/json+ld, etc.
     * @param epcisDocumentSchema type of EPCIS Document schema against which the document needs to be validated against: Capture or Query schema.
     */
    public Multi<ValidationError> validate(final InputStream epcisInputData,
                                           final String mediaType,
                                           final EPCISDocumentType epcisDocumentSchema,
                                           final EPCISVersion epcisVersion) {

        final Optional<Validator> validator = findValidator(mediaType, epcisVersion);

        if (validator.isEmpty()) {
            // if there is no validator then throw the exception
            return Multi.createFrom().failure(() -> unsupported(mediaType, epcisVersion));
        }

        if (EPCISDocumentType.CAPTURE.equals(epcisDocumentSchema)) {
            return validator.get().validateAgainstCaptureSchema(epcisInputData);
        }

        if (EPCISDocumentType.QUERY.equals(epcisDocumentSchema)) {
            return validator.get().validateAgainstQuerySchema(epcisInputData);
        }


        return Multi.createFrom().failure(
                () -> new UnsupportedOperationException("Unsupported schema type : " + epcisDocumentSchema));
    }

    // Creates only the validator this request needs, the schemas behind it are loaded once and shared
    private Optional<Validator> findValidator(final String mediaType, final EPCISVersion epcisVersion) {
        if (!EPCISVersionSupport.supportedFor(mediaType).contains(epcisVersion)) {
            return Optional.empty();
        }

        final boolean json = mediaType.toLowerCase(Locale.ROOT).contains(EPCIS.JSON_FORMAT);
        return Optional.ofNullable(switch (epcisVersion) {
            case VERSION_1_2_0 -> new Xml12SchemaValidator(maxReportedErrors);
            case VERSION_2_0_0, VERSION_2_0_1 -> json ? jsonValidator(JsonSchemas.EPCIS_2_0) : new Xml20SchemaValidator(maxReportedErrors);
            case VERSION_2_1_0 -> json ? jsonValidator(JsonSchemas.EPCIS_2_1) : new Xml21SchemaValidator(maxReportedErrors);
            default -> null;
        });
    }

    private Validator jsonValidator(final JsonSchemas schemas) {
        return new JsonSchemaValidator(mapper, factory, schemas, maxReportedErrors);
    }

    private RuntimeException unsupported(final String mediaType, final EPCISVersion epcisVersion) {
        // For any unknown format
        if (EPCISVersionSupport.supportedFor(mediaType).isEmpty()) {
            return new UnsupportedOperationException("Unsupported media type : " + mediaType);
        }

        // for a known format with version we cannot validate (version problem)
        return new UnsupportedEPCISVersionException(epcisVersion.getVersion(), mediaType, EPCISVersionSupport.listFor(mediaType));
    }
}
