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
package io.openepcis.validation.message;

/**
 * Cuts very long text from a document, so an answer stays small whatever was sent.
 */
public final class TextLimits {
    private static final int VALUE_LIMIT = 500;
    private static final int MESSAGE_LIMIT = 10_000;

    // For one value or field name of the document
    public static String value(final String text) {
        return cut(text, VALUE_LIMIT);
    }

    // For a whole sentence or path
    public static String message(final String text) {
        return cut(text, MESSAGE_LIMIT);
    }

    private static String cut(final String text, final int limit) {
        if (text == null || text.length() <= limit) {
            return text;
        }
        // Never cut an emoji in half, such text cannot be written as JSON
        final int end = Character.isHighSurrogate(text.charAt(limit - 1)) ? limit - 1 : limit;
        return text.substring(0, end) + "...";
    }

    private TextLimits() {
    }
}
