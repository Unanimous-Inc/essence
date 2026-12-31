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
package dev.essence.core.events;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the shipped {@code events.yml} to the placeholders its flare announcement substitutes.
 *
 * <p>{@code Events#announce} replaces {@code {world}}, {@code {x}}, {@code {y}} and {@code {z}} by name. A token
 * spelled with a stray space, such as {@code { x}}, matches none of them and reaches every player with the brace
 * still in the sentence, so the configured text is scanned for every {@code {..}} token and each one must be a
 * placeholder that is actually substituted.</p>
 */
public class EventsShippedConfigPlaceholderTest {

    private static final Set<String> SUBSTITUTED = new LinkedHashSet<>(
            Arrays.asList("world", "x", "y", "z"));

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^}]*)\\}");

    @Test
    public void shippedFlareMessagesUseOnlySubstitutedPlaceholders() throws IOException {
        final Map<String, Object> events = readShippedEvents();
        final List<String> unknown = new ArrayList<>();
        int messages = 0;

        for (final Map.Entry<String, Object> event : events.entrySet()) {
            if (!(event.getValue() instanceof Map)) {
                continue;
            }
            final Object configured = ((Map<?, ?>) event.getValue()).get("flare-message");
            if (!(configured instanceof String)) {
                continue;
            }
            messages++;
            final Matcher matcher = PLACEHOLDER.matcher((String) configured);
            while (matcher.find()) {
                final String name = matcher.group(1);
                if (!SUBSTITUTED.contains(name)) {
                    unknown.add(event.getKey() + " " + matcher.group());
                }
            }
        }

        assertTrue(messages > 0, "the shipped events.yml declares no flare-message to scan, so this case cannot "
                + "catch a placeholder typo");
        assertTrue(unknown.isEmpty(), "the shipped events.yml declares a flare-message placeholder that "
                + "Events#announce never replaces, so the text renders the brace literally: " + unknown);
    }

    private static Map<String, Object> readShippedEvents() throws IOException {
        try (InputStream stream = Events.class.getResourceAsStream("/events.yml")) {
            assertNotNull(stream, "the shipped events.yml is not on the test classpath");
            final Object loaded = new Yaml().load(stream);
            assertTrue(loaded instanceof Map, "the shipped events.yml is not a YAML mapping");
            final Object events = ((Map<?, ?>) loaded).get("events");
            assertTrue(events instanceof Map, "the shipped events.yml declares no events map");
            return castMap(events);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(final Object value) {
        return (Map<String, Object>) value;
    }
}
