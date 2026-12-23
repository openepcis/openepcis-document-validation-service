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

import io.openepcis.constants.EPCIS;
import io.openepcis.constants.EPCISVersion;
import io.openepcis.validation.exception.SchemaValidationException;
import org.apache.commons.lang3.StringUtils;

import javax.xml.stream.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.ReadableByteChannel;
import java.nio.channels.WritableByteChannel;
import java.time.Instant;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EventModifier {
    private final ExecutorService executorService;
    private final XMLInputFactory inputFactory = XMLInputFactory.newInstance();
    private final XMLOutputFactory outputFactory = XMLOutputFactory.newInstance();

    public EventModifier(final ExecutorService executorService) {
        this.executorService = executorService;
        // EPCIS needs no DTD, and an external one would make the server open files or web addresses
        inputFactory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        inputFactory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    }

    public EventModifier() {
        // A virtual thread ends with its task, a pool per validator stayed behind
        this(Executors.newVirtualThreadPerTaskExecutor());
    }

    public InputStream modifyEvent(final InputStream input) {
        final BufferedInputStream captureInput = BufferedInputStream.class.isAssignableFrom(input.getClass())
                ? (BufferedInputStream) input
                : new BufferedInputStream(input);
        try {
            // scanFirstTag to determine if a single event or an epcis document. Checks the first element with mark/reset, so captureInput stays readable
            final String preScan = XMLTagPreScanUtil.scanFirstTag(captureInput);

            // Only for bare XML event document wrapper needs to be added rest return as is
            if (EPCIS.EPCIS_EVENT_TYPES.stream().anyMatch(preScan::contains) && !preScan.contains(EPCIS.EPCIS_DOCUMENT) && !preScan.contains(EPCIS.EPCIS_QUERY_DOCUMENT)) {
                // Only bareEvent so add wrapper
                return addDocumentWrapper(captureInput);
            }

            // for EPCISDocument or EPCISQueryDocument return as is
            return captureInput;
        } catch (Exception e) {
            throw new SchemaValidationException("Exception occurred during the modification of EPCIS event : " + e.getMessage(), e);
        }
    }

    public void copy(final InputStream inputStream, final OutputStream outputStream) {
        try (ReadableByteChannel src = Channels.newChannel(inputStream);
             WritableByteChannel dest = Channels.newChannel(outputStream)) {
            final ByteBuffer buffer = ByteBuffer.allocateDirect(1024);
            while (src.read(buffer) != -1) {
                buffer.flip();
                dest.write(buffer);
                buffer.compact();
            }
            buffer.flip();
            while (buffer.hasRemaining()) {
                dest.write(buffer);
            }
        } catch (Exception e) {
            throw new SchemaValidationException("Exception occurred during the copy of OutputStream to InputStream : " + e.getMessage(), e);
        }
    }

    // Add the document wrapper to single event
    public InputStream addDocumentWrapper(final InputStream captureInput) {
        try {
            final XMLStreamReader reader = inputFactory.createXMLStreamReader(captureInput);
            final PipedOutputStream pipedOutputStream = new PipedOutputStream();
            final PipedInputStream pipe = new PipedInputStream(pipedOutputStream);

            executorService.execute(
                    () -> {
                        try {
                            XMLStreamWriter writer = outputFactory.createXMLStreamWriter(pipedOutputStream);

                            writer.writeStartDocument();

                            writer.writeStartElement(EPCIS.EPCIS_NAMESPACE_PREFIX, EPCIS.EPCIS_DOCUMENT, EPCIS.EPCIS_2_0_XMLNS);
                            writer.writeAttribute(EPCIS.CREATION_DATE, Instant.now().toString());
                            // "2.0" for 2.0.1 too: schemaVersion is xsd:decimal, "2.0.1" would be invalid
                            writer.writeAttribute(EPCIS.SCHEMA_VERSION, EPCISVersion.VERSION_2_0_0.getSchemaVersion());
                            writer.writeNamespace(EPCIS.EPCIS_NAMESPACE_PREFIX, EPCIS.EPCIS_2_0_XMLNS);
                            writer.writeNamespace(EPCIS.XSI, EPCIS.XML_SCHEMA_INSTANCE);

                            writer.writeStartElement(EPCIS.EPCIS_BODY);
                            writer.writeStartElement(EPCIS.EVENT_LIST);

                            // read the event and append to writer
                            copyXmlEvent(reader, writer);

                            writer.writeEndElement(); // end EventList
                            writer.writeEndElement(); // end EPCISBody
                            writer.writeEndElement(); // end EPCISDocument

                            writer.writeEndDocument();
                            pipedOutputStream.close();
                        } catch (Exception e) {
                            try {
                                pipedOutputStream.write(e.getMessage().getBytes());
                                pipedOutputStream.close();
                                throw new SchemaValidationException("Exception occurred during the adding of document wrapper to EPCIS event : " + e.getMessage(), e);
                            } catch (IOException ex) {
                                throw new SchemaValidationException("Exception occurred during the adding of document wrapper to EPCIS event : " + ex.getMessage(), ex);
                            }
                        }
                    });
            return pipe;
        } catch (Exception e) {
            throw new SchemaValidationException("Exception occurred during the addition of Document wrapper to event : " + e.getMessage(), e);
        }
    }

    private void copyXmlEvent(final XMLStreamReader reader, final XMLStreamWriter writer) {
        try {
            while (reader.hasNext()) {
                int event = reader.next();

                if (event == XMLStreamConstants.START_ELEMENT) {
                    // Get namespace of the element Null or empty means direct event <TransformationEvent> (not <TransformationEvent xmlns:example="http://ns.example.com/epcis/">
                    final String elementNs = reader.getNamespaceURI();

                    // if empty directly add unqualified name
                    if (StringUtils.isBlank(elementNs)) {
                        writer.writeStartElement(reader.getLocalName());
                    } else {
                        final String prefix = reader.getPrefix();
                        writer.writeStartElement(prefix == null ? "" : prefix, reader.getLocalName(), elementNs);
                    }

                    // Add all the namespaces associated with xml tag
                    for (int i = 0; i < reader.getNamespaceCount(); i++) {
                        final String nsPrefix = reader.getNamespacePrefix(i);
                        writer.writeNamespace(nsPrefix == null ? "" : nsPrefix, reader.getNamespaceURI(i));
                    }

                    // Add all the attributes associated with xml tag
                    for (int i = 0; i < reader.getAttributeCount(); i++) {
                        final String attrNs = reader.getAttributeNamespace(i);

                        if (StringUtils.isEmpty(attrNs)) {
                            writer.writeAttribute(reader.getAttributeLocalName(i), reader.getAttributeValue(i));
                        } else {
                            writer.writeAttribute(reader.getAttributePrefix(i), attrNs, reader.getAttributeLocalName(i), reader.getAttributeValue(i));
                        }
                    }
                } else if (event == XMLStreamConstants.END_ELEMENT) {
                    writer.writeEndElement();
                } else if (event == XMLStreamConstants.CHARACTERS) {
                    writer.writeCharacters(reader.getText());
                }
            }
        } catch (Exception e) {
            throw new SchemaValidationException("Exception occurred during the copying of EPCIS event : " + e.getMessage(), e);
        }
    }
}
