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
package io.openepcis.validation.model.xml;

import com.fasterxml.jackson.annotation.JsonValue;
import io.openepcis.validation.model.ValidationError;
import jakarta.xml.bind.JAXBContext;
import jakarta.xml.bind.JAXBException;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlElementWrapper;
import jakarta.xml.bind.annotation.XmlRootElement;
import jakarta.xml.bind.annotation.XmlType;

import java.io.IOException;
import java.io.OutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;

@XmlRootElement(name = "ValidationResult")
@XmlType(name = "ValidationResult")
public class ValidationResult {
  // A JSON value may contain control characters, which would make the whole XML answer unreadable
  private static final Pattern NOT_ALLOWED_IN_XML =
      Pattern.compile("[^\\t\\n\\r\\x20-\\uD7FF\\uE000-\\uFFFD\\x{10000}-\\x{10FFFF}]");

  @XmlElementWrapper(name = "errors")
  @XmlElement(name = "ValidationError")
  private List<ValidationError> errors;

  // Its own context, the one shared by the OpenEPCIS services does not know this class
  private static final class XmlContext {
    private static final JAXBContext INSTANCE = create();

    private static JAXBContext create() {
      try {
        return JAXBContext.newInstance(ValidationResult.class);
      } catch (JAXBException e) {
        throw new IllegalStateException("Failed to prepare the XML form of the validation errors", e);
      }
    }
  }

  public ValidationResult() {
  }

  public ValidationResult(List<ValidationError> errors) {
    this.errors = errors;
  }

  // As JSON the answer is the plain list of errors
  @JsonValue
  public List<ValidationError> getErrors() {
    return this.errors;
  }

  public void setErrors(List<ValidationError> errors) {
    this.errors = errors;
  }

  public void writeXml(final OutputStream output) throws IOException {
    final StringWriter xml = new StringWriter();
    try {
      XmlContext.INSTANCE.createMarshaller().marshal(this, xml);
      output.write(NOT_ALLOWED_IN_XML.matcher(xml.toString()).replaceAll("\uFFFD").getBytes(StandardCharsets.UTF_8));
    } catch (JAXBException e) {
      throw new IllegalStateException("Failed to write the validation errors as XML", e);
    }
  }

  @Override
  public boolean equals(Object o) {
    if (o == this) return true;
    if (!(o instanceof ValidationResult)) return false;
    ValidationResult other = (ValidationResult) o;
    if (!other.canEqual((Object) this)) return false;
    Object this$errors = this.getErrors();
    Object other$errors = other.getErrors();
    if (this$errors == null ? other$errors != null : !this$errors.equals(other$errors)) return false;
    return true;
  }

  protected boolean canEqual(Object other) {
    return other instanceof ValidationResult;
  }

  @Override
  public int hashCode() {
    int PRIME = 59;
    int result = 1;
    Object $errors = this.getErrors();
    result = result * PRIME + ($errors == null ? 43 : $errors.hashCode());
    return result;
  }

  @Override
  public String toString() {
    return "ValidationResult(errors=" + this.getErrors() + ")";
  }
}
