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
package dev.essence.core.i18n;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds every bundle to the shape a value has to have before the server can render it.
 *
 * <p>{@code Properties.load} turns <code>\\u00a7a</code> into the seven characters
 * <code>\\u00a7a</code>, not into {@code §a}: a value that carries a unicode escape twice-escaped
 * reaches the player as text rather than as colour, which is how two Norwegian usage lines shipped
 * as fragments of another key's line. Every bundle renders the same palette through the
 * {@code <primary>}/{@code <secondary>} tags instead, so a literal escape in a value is always an
 * export accident and never a shape this plugin emits.</p>
 *
 * <p>The check reads the values the way the plugin does - through {@code Properties.load} on the
 * UTF-8 reader - so an escape that the loader would resolve is not reported, and only one that
 * survives the loader is.</p>
 */
public class MessageBundleShapeTest {

    private static final Pattern UNICODE_ESCAPE = Pattern.compile("\\\\u[0-9a-fA-F]{4}");

    private static final String MESSAGES = "messages";

    @Test
    public void testNoValueCarriesALiteralUnicodeEscape() throws IOException {
        final List<String> offenders = new ArrayList<>();
        for (final Map.Entry<String, String> entry : readBundles().entrySet()) {
            if (UNICODE_ESCAPE.matcher(entry.getValue()).find()) {
                offenders.add(entry.getKey() + " = " + abbreviate(entry.getValue()));
            }
        }

        assertTrue(offenders.isEmpty(), "these values carry a literal unicode escape, which the server shows to the"
                + " player as text instead of a colour (write the colour as a <primary>/<secondary> tag or as §"
                + " directly): " + offenders);
    }

    /**
     * Every value in every bundle, keyed by {@code bundle:key} so a failure names the file as well as the key.
     *
     * @return the rendered values
     * @throws IOException when a bundle cannot be read
     */
    private static Map<String, String> readBundles() throws IOException {
        final Map<String, String> values = new TreeMap<>();
        for (final Map.Entry<String, URL> bundle : MessageBundleFixtures.findBundles().entrySet()) {
            final String name = bundle.getKey();
            if (!name.startsWith(MESSAGES) || !name.endsWith(".properties")) {
                continue;
            }
            for (final Map.Entry<String, String> entry : MessageBundleFixtures.read(bundle.getValue()).entrySet()) {
                values.put(name + ":" + entry.getKey(), entry.getValue());
            }
        }
        return values;
    }

    private static String abbreviate(final String value) {
        return value.length() <= 80 ? value : value.substring(0, 80) + "...";
    }
}
