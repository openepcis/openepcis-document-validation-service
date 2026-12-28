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

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.PathType;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaValidatorsConfig;
import com.networknt.schema.ValidationMessage;
import io.openepcis.constants.EPCIS;
import io.openepcis.reactive.publisher.ObjectNodePublisher;
import io.openepcis.validation.Validator;
import io.openepcis.validation.config.ValidationDefaults;
import io.openepcis.validation.exception.SchemaValidationException;
import io.openepcis.validation.message.JsonErrorFormatter;
import io.openepcis.validation.message.MessageTemplates;
import io.openepcis.validation.model.ValidationError;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.smallrye.mutiny.Multi;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

@RegisterForReflection(targets = JsonSchemaFactory.class)
public class JsonSchemaValidator implements Validator {

    // Errors below here belong to the body, which is validated event by event instead.
    private static final String BODY_PREFIX = "$." + EPCIS.EPCIS_BODY_IN_CAMEL_CASE;

    // One shared instance: the factory compiles a cached schema again when it is asked with another config
    private static final SchemaValidatorsConfig SCHEMA_CONFIG = SchemaValidatorsConfig.builder()
            .pathType(PathType.LEGACY)
            .errorMessageKeyword("message")
            .nullableKeywordEnabled(true)
            .build();

    private static final int PRESCAN_LIMIT = 65536;
    // Only a document has these fields, an event or a query does not
    private static final Set<String> DOCUMENT_FIELDS = Set.of(EPCIS.EPCIS_HEADER_IN_CAMEL_CASE, EPCIS.EPCIS_BODY_IN_CAMEL_CASE);
    private static final JsonErrorFormatter FORMATTER = new JsonErrorFormatter();

    private final ObjectMapper mapper;
    private final JsonFactory prescanFactory;
    private final JsonSchemaFactory schemaFactory;
    private final JsonSchemas schemas;
    private final int maxReportedErrors;

    // Kept so existing callers and tests compile without passing configuration.
    public JsonSchemaValidator(final ObjectMapper objectMapper, final JsonSchemaFactory validatorFactory) {
        this(objectMapper, validatorFactory, JsonSchemas.EPCIS_2_0, ValidationDefaults.MAX_REPORTED_ERRORS);
    }

    public JsonSchemaValidator(final ObjectMapper objectMapper,
                               final JsonSchemaFactory validatorFactory,
                               final JsonSchemas schemas,
                               final int maxReportedErrors) {
        this.mapper = objectMapper;
        this.schemaFactory = validatorFactory;
        this.schemas = schemas;
        this.maxReportedErrors = maxReportedErrors > 0 ? maxReportedErrors : ValidationDefaults.MAX_REPORTED_ERRORS;

        // the pre-scan must not close the body, the publisher still has to read it
        this.prescanFactory = new JsonFactory().disable(JsonParser.Feature.AUTO_CLOSE_SOURCE);
    }

    /**
     * Loads the schema on first use, later calls get the same one from the cache of the factory.
     * Share one factory between validators, a new factory starts with an empty cache.
     */
    JsonSchema schema(final SchemaLocation location) {
        return schemaFactory.getSchema(location, SCHEMA_CONFIG);
    }

    @Override
    public Multi<ValidationError> validateAgainstCaptureSchema(final InputStream epcisInputData) throws SchemaValidationException {
        return validate(epcisInputData, false, "Capture");
    }

    @Override
    public Multi<ValidationError> validateAgainstQuerySchema(final InputStream epcisInputData) throws SchemaValidationException {
        return validate(epcisInputData, true, "Query");
    }

    private Multi<ValidationError> validate(final InputStream epcisInputData,
                                            final boolean queryRequested,
                                            final String label) {
        // lazy read so nothing read until subscription
        final Multi<ValidationError> errors = Multi.createFrom().deferred(() -> {
            try {
                final BufferedInputStream body = new BufferedInputStream(epcisInputData);
                final byte[] start = firstPart(body);
                final Map<String, String> fields = topLevelFields(start, EPCIS.TYPE);
                final String type = fields.get(EPCIS.TYPE);

                // JSON fields have no fixed order, so the type of a document may come after its events or be missing
                if (!fields.containsKey(EPCIS.TYPE) && !Collections.disjoint(fields.keySet(), DOCUMENT_FIELDS)) {
                    return streamDocument(body, queryRequested ? EPCIS.EPCIS_QUERY_DOCUMENT : EPCIS.EPCIS_DOCUMENT, start);
                }

                // there is no type EPCISDocument/EPCISQueryDocument: a literal query when one was asked for, else a document missing its type
                if (type == null) {
                    return single(body, schema(queryRequested ? schemas.queryParameters : schemas.document));
                }

                // if type is EPCISDocument/EPCISQueryDocument then use ObjectNodePublisher to stream and validate event-by-event from eventsList
                if (EPCIS.EPCIS_DOCUMENT.equals(type) || EPCIS.EPCIS_QUERY_DOCUMENT.equals(type)) {
                    return streamDocument(body, type, start);
                }

                // If none match then treat is as bareEvent
                return single(body, schema(schemas.document));
            } catch (Exception exception) {
                return Multi.createFrom().failure(new SchemaValidationException("Exception occurred during validation against EPCIS JSON " + label + " schema : " + exception.getMessage(), exception));
            }
        });

        // Broken JSON is a problem of the document, so it is reported like any other error
        return errors.onFailure(failure -> ExceptionUtils.throwableOfType(failure, JsonProcessingException.class) != null)
                .recoverWithItem(failure -> malformed(ExceptionUtils.throwableOfType(failure, JsonProcessingException.class)));
    }

    // Reads only the first part of the body, then rewinds so the validation reads from the start
    private static byte[] firstPart(final BufferedInputStream body) throws IOException {
        body.mark(PRESCAN_LIMIT);
        final byte[] start = body.readNBytes(PRESCAN_LIMIT);
        body.reset();
        return start;
    }

    // The top level fields found in the first part, up to and including the field to stop at
    private Map<String, String> topLevelFields(final byte[] start, final String stopAt) {
        final Map<String, String> fields = new HashMap<>();
        try (JsonParser parser = prescanFactory.createParser(start)) {
            if (parser.nextToken() == JsonToken.START_OBJECT) {
                while (parser.nextToken() == JsonToken.FIELD_NAME) {
                    final String name = parser.currentName();
                    parser.nextToken();
                    fields.put(name, parser.getValueAsString());
                    if (name.equals(stopAt)) {
                        break;
                    }
                    parser.skipChildren();
                }
            }
        } catch (IOException endOfFirstPart) {
            // expected for a large document, and broken JSON is reported by the validation itself
        }
        return fields;
    }

    //  A single object: a literal query, or one bare event. Never an event list.
    private Multi<ValidationError> single(final InputStream body, final JsonSchema schema) throws IOException {
        final JsonNode node = mapper.readTree(body);
        final List<ValidationError> errors = cap(FORMATTER.format(node, schema.validate(node)));
        return Multi.createFrom().iterable(errors);
    }

    // Stream EPCISDocument/EPCISQueryDocument to validate event-by-event from eventsList
    private Multi<ValidationError> streamDocument(final InputStream body, final String documentType, final byte[] start) throws IOException {
        // Path to read get the eventsList
        final String eventListPath = EPCIS.EPCIS_QUERY_DOCUMENT.equals(documentType) ? EPCIS.QUERY_EVENT_LIST_PATH : EPCIS.CAPTURE_EVENT_LIST_PATH;
        final JsonSchema documentSchema = schema(schemas.document);
        final JsonSchema eventSchema = schema(schemas.event);
        final AtomicInteger nextEvent = new AtomicInteger();
        final AtomicBoolean headerSeen = new AtomicBoolean();
        final AtomicLong kept = new AtomicLong();
        final int reportable = Math.max(1, maxReportedErrors - 1);

        return Multi.createFrom()
                .publisher(ObjectNodePublisher.<ObjectNode>fromInputStream(body))
                .onItem()
                .transformToMultiAndConcatenate(node -> {
                    final String nodeType = node.path(EPCIS.TYPE).asText("");
                    final boolean header = EPCIS.EPCIS_DOCUMENT.equals(nodeType) || EPCIS.EPCIS_QUERY_DOCUMENT.equals(nodeType);
                    if (header) {
                        headerSeen.set(true);
                    }
                    //Validate header or event depending on type separately
                    return Multi.createFrom().iterable(
                            header
                                    ? validateHeader(node, documentSchema)
                                    : validateEvent(node, eventSchema, eventListPath, nextEvent.getAndIncrement()));
                })
                // no header means a required field is missing, even when events came through
                .onCompletion().continueWith(() -> headerSeen.get() ? List.<ValidationError>of() : List.of(unreadable(start)))
                // one more than we show, which is what proves more exist without counting
                .select().first(maxReportedErrors)
                // that extra one is dropped, it only served as proof that there were more than the limit, so report a single limitExceeded error instead
                .select().where(error -> kept.incrementAndGet() <= reportable)
                .onCompletion().continueWith(() -> kept.get() > reportable ? List.of(limitExceeded(reportable)) : List.<ValidationError>of());
    }

    // Validates the header/envelope against GS1 schema by adding empty eventsList so it validates
    private List<ValidationError> validateHeader(final ObjectNode header, final JsonSchema documentSchema) {
        header.putObject(EPCIS.EPCIS_BODY_IN_CAMEL_CASE);
        final List<ValidationError> envelope = new ArrayList<>();
        for (final ValidationError error : FORMATTER.format(null, documentSchema.validate(header))) {
            final String at = error.getLocation();
            if (at == null || !at.startsWith(BODY_PREFIX)) {
                envelope.add(error);
            }
        }
        return envelope;
    }


    private List<ValidationError> validateEvent(final ObjectNode event,
                                                final JsonSchema eventSchema,
                                                final String eventListPath,
                                                final int index) {
        final Set<ValidationMessage> messages = eventSchema.validate(event);
        // formatEvent turns $.eventTime back into $.epcisBody.eventList[3].eventTime
        final String eventType = event.path(EPCIS.TYPE).asText(null);
        return messages.isEmpty() ? List.of() : FORMATTER.formatEvent(eventListPath, index, eventType, messages);
    }

    // Applies the limit to a single object result, where there is no stream to cut short.
    private List<ValidationError> cap(final List<ValidationError> all) {
        final int reportable = Math.max(1, maxReportedErrors - 1);
        if (all.size() <= reportable) {
            return all;
        }
        final List<ValidationError> capped = new ArrayList<>(all.subList(0, reportable));
        capped.add(limitExceeded(reportable));
        return capped;
    }

    // The parser knows the exact place where the document stops being JSON
    private ValidationError malformed(final JsonProcessingException problem) {
        final ValidationError error = new ValidationError();
        error.setType("invalid");
        if (problem.getLocation() != null) {
            error.setLine(problem.getLocation().getLineNr());
            error.setColumn(problem.getLocation().getColumnNr());
        }
        error.setMessage(MessageTemplates.render(
                MessageTemplates.keyword("document.malformed"),
                Map.of("reason", problem.getOriginalMessage())));
        return error;
    }

    // The parser produced nothing so was unable to read the documents report it instead of reporting a clean document.
    private ValidationError unreadable(final byte[] start) {
        final Set<String> found = topLevelFields(start, null).keySet();
        final List<String> missing = EPCIS.REQUIRED_DOCUMENT_FIELDS.stream().filter(field -> !found.contains(field)).toList();

        final ValidationError error = new ValidationError();
        error.setType("required");
        error.setLocation("$");
        error.setField(String.join(", ", missing));
        error.setMessage(MessageTemplates.render(
                MessageTemplates.keyword("document.unreadable"),
                Map.of("fields", String.join(" and ", missing))));
        return error;
    }

    // The last entry in errors when limit is exceeded, so a capped list is never mistaken for a complete one.
    private ValidationError limitExceeded(final int limit) {
        final ValidationError error = new ValidationError();
        error.setType("limitExceeded");
        error.setMessage(MessageTemplates.hasKeyword("limit.exceeded")
                ? MessageTemplates.render(MessageTemplates.keyword("limit.exceeded"), Map.of("limit", String.valueOf(limit)))
                : "Validation stopped after " + limit + " problems. This document has more.");
        return error;

    }
}
