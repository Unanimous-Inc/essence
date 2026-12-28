/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.statusapi;

import java.util.List;
import java.util.Locale;

/**
 * The small amount of JSON the status API answers with: quoted strings, two-decimal TPS numbers and a string list.
 */
final class Json {

    private static final char BACKSLASH = (char) 92;

    private Json() {
    }

    /**
     * Quotes a string for a JSON document, escaping what JSON requires and the control characters that would break
     * a single-line response.
     *
     * @param value the text to quote
     * @return the quoted, escaped string
     */
    static String quote(final String value) {
        if (value == null) {
            return "null";
        }
        final StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            final char c = value.charAt(i);
            if (c == '"') {
                out.append(BACKSLASH).append('"');
            } else if (c == BACKSLASH) {
                out.append(BACKSLASH).append(BACKSLASH);
            } else if (c == '\n') {
                out.append(BACKSLASH).append('n');
            } else if (c == '\r') {
                out.append(BACKSLASH).append('r');
            } else if (c == '\t') {
                out.append(BACKSLASH).append('t');
            } else if (c < 32) {
                out.append(BACKSLASH).append('u').append(String.format(Locale.ROOT, "%04x", (int) c));
            } else {
                out.append(c);
            }
        }
        return out.append('"').toString();
    }

    /**
     * Formats a TPS figure with two decimals so the value reads the same in every locale.
     *
     * @param tps the ticks per second
     * @return the JSON number
     */
    static String number(final double tps) {
        return String.format(Locale.ROOT, "%.2f", tps);
    }

    /**
     * Renders a JSON array of quoted strings, oldest first.
     *
     * @param values the strings to list
     * @return the array text
     */
    static String stringArray(final List<String> values) {
        final StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(quote(values.get(i)));
        }
        return out.append(']').toString();
    }

    /**
     * Renders a JSON array of TPS numbers with two decimals, oldest first.
     *
     * @param values the samples to list
     * @return the array text
     */
    static String numberArray(final List<Double> values) {
        final StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(number(values.get(i)));
        }
        return out.append(']').toString();
    }
}
