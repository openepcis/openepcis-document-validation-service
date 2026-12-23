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
package io.openepcis.validation.rest.resource.test;

import io.openepcis.constants.EPCISVersion;
import io.openepcis.validation.EPCISVersionSupport;
import io.openepcis.validation.rest.resource.ValidationResource;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SupportedVersionsTest {

    // The version list shown in Swagger is written by hand, it must match what the service accepts
    @Test
    void swaggerListsTheSupportedVersions() throws NoSuchMethodException {
        final Schema versionHeader = ValidationResource.class
                .getMethod("validateEvents", String.class, String.class, InputStream.class)
                .getParameters()[0]
                .getAnnotation(Parameter.class)
                .schema();
        final Set<String> supported = EPCISVersionSupport.supportedFor("application/xml").stream()
                .map(EPCISVersion::getVersion)
                .collect(Collectors.toSet());

        assertEquals(supported, Set.of(versionHeader.enumeration()));
        assertEquals(EPCISVersionSupport.DEFAULT_VERSION.getVersion(), versionHeader.defaultValue());
    }
}
