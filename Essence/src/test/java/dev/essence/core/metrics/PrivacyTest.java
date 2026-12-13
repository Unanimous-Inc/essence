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
package dev.essence.core.metrics;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PrivacyTest {

    private static final String UUID = "123e4567-e89b-12d3-a456-426614174000";
    private static final String IP = "203.0.113.42";
    private static final String PLAYER = "Herobrine";
    private static final String MESSAGE = "super-secret-message";
    private static final String PATH = "/home/hero/.minecraft/world/secret.yml";

    @Test
    public void catalogPreviewContainsOnlyNumbersAndClosedVocabulary() {
        final Map<String, String> preview = MetricsCatalog.preview(new MetricsRegistry());
        final StringBuilder builder = new StringBuilder();
        for (final Map.Entry<String, String> entry : preview.entrySet()) {
            builder.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        assertClean(builder.toString());
    }

    @Test
    public void aFullSnapshotContainsNoIdentifiersOrContent() {
        final MetricsRegistry registry = new MetricsRegistry();
        registry.increment(MetricsCatalog.KEY_CHAT_MESSAGES);
        registry.increment(MetricsCatalog.KEY_MAIL_SENT);
        registry.add(MetricsCatalog.TELEPORT_PREFIX + "home", 3L);
        registry.setGauge(MetricsCatalog.KEY_ACCOUNTS, () -> 12L);
        registry.setStringGauge(MetricsCatalog.KEY_MODULES, () -> "core");

        final MetricsSnapshot snapshot = registry.snapshot();
        assertFalse(snapshot.getNumbers().isEmpty());
        assertFalse(snapshot.getStrings().isEmpty());
        assertClean(snapshot.asText());
    }

    @Test
    public void theLogHandlerKeepsOnlyACategory() {
        final MetricsRegistry registry = new MetricsRegistry();
        final MetricsLogHandler handler = new MetricsLogHandler(registry);
        final LogRecord record = new LogRecord(Level.SEVERE,
                "Could not load " + PLAYER + " (" + UUID + ") from " + IP + ": " + MESSAGE + " at " + PATH);
        record.setLoggerName("Essence");
        record.setThrown(new IllegalStateException(MESSAGE + " " + PATH));

        handler.publish(record);

        final String text = registry.snapshot().asText();
        assertTrue(text.contains(MetricsCatalog.KEY_ERRORS_TOTAL + "=1"));
        assertFalse(text.contains(PLAYER));
        assertFalse(text.contains(UUID));
        assertFalse(text.contains(IP));
        assertFalse(text.contains(MESSAGE));
        assertFalse(text.contains("secret.yml"));
        assertClean(text);
    }

    private static void assertClean(final String text) {
        assertFalse(text.contains("/"), text);
        assertFalse(text.contains("\\"), text);
        assertFalse(text.contains(PLAYER), text);
        assertFalse(text.contains(MESSAGE), text);
        assertFalse(text.contains(IP), text);
        assertFalse(text.matches("(?s).*[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}.*"), text);
    }
}
