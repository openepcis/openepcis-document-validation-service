<p align="center">
  <img src="https://openepcis.io/img/openepcis-logo.svg" alt="OpenEPCIS" width="30%">
</p>

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Release](https://img.shields.io/github/v/release/openepcis/openepcis-document-validation-service)](https://github.com/openepcis/openepcis-document-validation-service/releases)
[![Stars](https://img.shields.io/github/stars/openepcis/openepcis-document-validation-service?style=social)](https://github.com/openepcis/openepcis-document-validation-service)

<h1 align="center">OpenEPCIS Document Validation Service</h1>

Validates if a provided [EPCIS](https://www.gs1.org/standards/epcis) document follows the GS1 standard, and informs in plain language what is wrong when it does not. Works with EPCIS 2.0 and 2.1 JSON/JSON-LD, and with EPCIS 1.2, 2.0 and 2.1 XML.

## Why

An EPCIS document that looks fine can still be rejected, and the reason is usually buried in the schema. A validator that responds with `does not match the uri pattern` leaves users guessing which field is wrong. This service answers with the field, the value the user provided, and where in the document the issue lies. For example, if the document contains an invalid `bizStep` such as `transforming`, it responds with:

```
"transforming" is not a standard EPCIS business step for bizStep in event 1 (ObjectEvent).
Did you mean "transporting"? Use one of the 41 standard steps (accepting, arriving, assembling,
collecting, commissioning, consigning and 35 more), or, for a step of your own, a full web address
such as https://example.com/bizStep/transforming.
```

Each invalid value gives one error, so a single mistake does not cause a chain of errors. Everything runs locally: the schemas are bundled in the jar and no network access is needed.

## Getting started

You need Java 25 and Maven. Run the demo service in dev mode, it listens on port 9000 with Swagger UI at [localhost:9000/q/swagger-ui](http://localhost:9000/q/swagger-ui):

```bash
git clone https://github.com/openepcis/openepcis-document-validation-service.git
cd openepcis-document-validation-service
mvn -pl quarkus/rest-app -am quarkus:dev
```

Send it a document:

```bash
curl -X POST 'http://localhost:9000/api/events/validate' \
  -H 'Content-Type: application/json' \
  -H 'GS1-EPCIS-Version: 2.0.1' \
  --data-binary @my-epcis-document.json
```

An empty `200` means the document is valid. A `400` returns the list of problems.

## The API

`POST /api/events/validate`

|                             |                                                                           |
|-----------------------------|---------------------------------------------------------------------------|
| Request body                | an EPCIS document or a single event, up to 30 MB                          |
| `Content-Type`              | `application/json`, `application/ld+json` or `application/xml`            |
| `GS1-EPCIS-Version` header  | `2.0.1` (default), `2.0.0` or `2.1.0`; XML also accepts `1.2.0`           |
| `epcisDocumentSchema` query | `capture` (default) or `query`                                            |
| `Accept`                    | `application/json` for a JSON array, `application/xml` for XML            |

| Response | Meaning                                   |
|----------|-------------------------------------------|
| `200`    | valid, empty body                         |
| `400`    | not valid, body lists the problems        |
| `413`    | document is too large                     |
| `415`    | media type or EPCIS version not supported |

### Example error

```json
[
  {
    "type": "enum",
    "location": "$.epcisBody.eventList[0].bizStep",
    "schemaPath": "https://ref.gs1.org/standards/epcis/2.0.1/epcis-json-schema.json#/definitions/bizStep/anyOf/1/enum",
    "message": "\"transforming\" is not a standard EPCIS business step for bizStep in event 1 (ObjectEvent). ...",
    "field": "bizStep",
    "value": "transforming",
    "eventIndex": 0,
    "eventType": "ObjectEvent",
    "suggestion": "transporting",
    "allowedValues": ["accepting", "arriving", "assembling", "..."]
  }
]
```

`message` is written for a human to read. The other fields are there so a UI can do more with it:

- `location` is a JSON path, so an editor can jump straight to the line. XML errors have `line` and `column` instead.
- `schemaPath` is the schema rule that failed.
- `field`, `value`, `eventIndex` and `eventType` let you say "event 6, bizStep" without parsing text. `eventIndex` starts at 0.
- `suggestion` is the closest standard value, when the wrong one is a near miss.
- `allowedValues` is the full list, kept out of the message so it can sit behind a "show all" toggle.

## Use it as a library

For a Quarkus application, add the extension. It provides the `SchemaValidator` bean:

```xml
<dependency>
    <groupId>io.openepcis.quarkus</groupId>
    <artifactId>quarkus-document-validation-service</artifactId>
</dependency>
```

EPCIS 2.1 is a draft, not ratified as of 01/2027; validating against it needs a release of this service newer than 0.9.7. To get the HTTP endpoint as well, add `openepcis-document-validation-rest-api` or, for a plain servlet, `openepcis-document-validation-servlet-api` (both with groupId `io.openepcis`).

Calling the validator directly:

```java
// SchemaValidator is @RequestScoped, so inject it instead of keeping one instance around
@Inject
SchemaValidator schemaValidator;

final Multi<ValidationError> errors = schemaValidator.validate(
        document,                      // InputStream
        "application/json",            // media type decides JSON or XML
        EPCISDocumentType.CAPTURE,     // or QUERY
        EPCISVersion.VERSION_2_0_1);   // the version to validate against
```

The stream stays empty when the document is valid. Each problem arrives as an item, so you can react to the first one without waiting for the rest. It only fails when validation itself broke, for example on an unsupported version.

## Project layout

| Module                                  | What it does                                               |
|-----------------------------------------|------------------------------------------------------------|
| `core`                                  | the validator and the bundled schemas. No web dependencies |
| `rest-api`                              | JAX-RS resource returning `Uni<RestResponse<?>>`           |
| `servlet-api`                           | the same endpoint as a plain servlet                       |
| `quarkus/runtime`, `quarkus/deployment` | Quarkus extension pair                                     |
| `quarkus/rest-app`                      | runnable demo service                                      |
| `restassured`                           | shared HTTP test suite, so both front ends behave the same |

The error wording lives in `core/src/main/resources/validation-messages/epcis-validation-messages.yaml`, so you can reword a message without changing Java code.

## Building

```bash
mvn clean install                                    # everything
mvn -pl core test                                    # one module
mvn -pl core test -Dtest=JsonValidationMessageTest   # one test class
mvn -pl quarkus/rest-app -am verify -Pnative         # native image
```

Test documents come from [openepcis-test-resources](https://github.com/openepcis/openepcis-test-resources), including the deliberately broken ones used to check the error messages.

## Contributing

Bug reports, new test documents and better error wording are all welcome. If a message left you guessing, please open an issue for it.

## Related

- [OpenEPCIS Tools](https://tools.openepcis.io/) - open source EPCIS tools and services
- [OpenEPCIS](https://openepcis.io/) - Read more about OpenEPCIS
- [OpenEPCIS Test Resources](https://github.com/openepcis/openepcis-test-resources) - EPCIS documents used for testing
- [benelog GmbH & Co. KG](https://www.benelog.com/) - Company behind OpenEPCIS
- [GS1 EPCIS Standard](https://www.gs1.org/standards/epcis) - Learn more about EPCIS

## License

Licensed under the [Apache License 2.0](LICENSE).
