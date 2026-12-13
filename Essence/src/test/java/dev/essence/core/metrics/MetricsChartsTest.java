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

import org.bstats.charts.CustomChart;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MetricsChartsTest {

    @Test
    public void everyChartComesFromTheCatalogAndBuildsOnEmptyState() {
        final RecordingSink sink = new RecordingSink();
        final MetricsRegistry registry = new MetricsRegistry();
        MetricsCatalog.register(sink, registry, () -> true);

        final Map<String, String> preview = MetricsCatalog.preview(registry);
        assertEquals(preview.keySet(), sink.getCharts().keySet());

        for (final Map.Entry<String, CustomChart> entry : sink.getCharts().entrySet()) {
            final Object json = entry.getValue().getRequestJsonObject(
                    (message, throwable) -> {
                        throw new AssertionError("chart " + entry.getKey() + " failed: " + message);
                    }, false);
            assertNotNull(json, entry.getKey());
            final String text = json.toString();
            assertTrue(text.contains("\"chartId\":\"" + entry.getKey() + "\""),
                    "chart registered as " + entry.getKey() + " ships under a different id: " + text);
            assertFalse(text.contains("/"), entry.getKey());
            assertFalse(text.contains("\\"), entry.getKey());
        }
    }

    @Test
    public void defaultStateUsesOnlyTheClosedVocabulary() {
        assertClosedVocabulary(new MetricsRegistry());
    }

    @Test
    public void hostileValuesCannotEscapeTheClosedVocabulary() {
        final MetricsRegistry registry = new MetricsRegistry();
        registry.setStringGauge(MetricsCatalog.KEY_MODULES, () -> "core, +discord (build 42)");
        registry.setStringGauge(MetricsCatalog.KEY_ECONOMY_PLUGIN, () -> "/home/hero/secret.yml");
        registry.setStringGauge(MetricsCatalog.KEY_ECONOMY_BACKEND, () -> "EvilEconomy by 203.0.113.42");
        registry.setStringGauge(MetricsCatalog.KEY_PERMS_PLUGIN, () -> "Herobrine");
        registry.setStringGauge(MetricsCatalog.KEY_PERMS_BACKEND,
                () -> "123e4567-e89b-12d3-a456-426614174000");
        registry.setStringGauge(MetricsCatalog.KEY_TPS_BAND, () -> "20.0 on host-42.internal");

        assertClosedVocabulary(registry);
    }

    @Test
    public void knownBackendNamesSurviveClassification() {
        assertEquals("LuckPerms", MetricsCatalog.classify("LuckPerms (LuckPerms)", MetricsCatalog.BACKENDS, "Other"));
        assertEquals("CMI", MetricsCatalog.classify("CMI Economy", MetricsCatalog.ECONOMY_PLUGINS, "Other"));
        assertEquals("Vault", MetricsCatalog.classify("vault", MetricsCatalog.ECONOMY_PLUGINS, "Other"));
        assertEquals("Other", MetricsCatalog.classify("SomePrivateEconomy", MetricsCatalog.BACKENDS, "Other"));
        assertEquals("Other", MetricsCatalog.classify(null, MetricsCatalog.BACKENDS, "Other"));
    }

    @Test
    public void aDisabledGateStopsEveryChart() {
        final RecordingSink sink = new RecordingSink();
        MetricsCatalog.register(sink, new MetricsRegistry(), () -> false);

        for (final Map.Entry<String, CustomChart> entry : sink.getCharts().entrySet()) {
            assertNull(entry.getValue().getRequestJsonObject((message, throwable) -> { }, false), entry.getKey());
        }
    }

    @Test
    public void aBrokenGaugeIsSkippedInsteadOfThrowing() {
        final RecordingSink sink = new RecordingSink();
        final MetricsRegistry registry = new MetricsRegistry();
        registry.setGauge(MetricsCatalog.KEY_ACCOUNTS, () -> {
            throw new IllegalStateException("boom");
        });
        MetricsCatalog.register(sink, registry, () -> true);

        final CustomChart accounts = sink.getCharts().get("accounts");
        assertNotNull(accounts);
        assertNotNull(accounts.getRequestJsonObject((message, throwable) -> {
            throw new AssertionError(message);
        }, false));
    }

    private static void assertClosedVocabulary(final MetricsRegistry registry) {
        final Set<String> allowed = new HashSet<>();
        allowed.addAll(MetricsCatalog.MODULES);
        allowed.addAll(MetricsCatalog.FEATURES);
        allowed.addAll(MetricsCatalog.INTEGRATIONS);
        allowed.addAll(MetricsCatalog.ECONOMY_PLUGINS);
        allowed.addAll(MetricsCatalog.PERMISSIONS_PLUGINS);
        allowed.addAll(MetricsCatalog.BACKENDS);
        allowed.addAll(MetricsCatalog.COMMAND_FAMILIES);
        allowed.addAll(MetricsCatalog.TELEPORT_TYPES);
        allowed.addAll(MetricsCatalog.MODERATION_TYPES);
        allowed.addAll(MetricsCatalog.SELECTOR_TYPES);
        allowed.addAll(MetricsCatalog.ERROR_CATEGORIES);
        allowed.addAll(MetricsCatalog.DISCORD_MESSAGE_DIRECTIONS);
        allowed.addAll(MetricsCatalog.XMPP_MESSAGE_DIRECTIONS);
        allowed.addAll(Arrays.asList("enabled", "disabled", "present", "absent", "used", "not-used",
                "unknown", "other", "linked", "unlinked", "Essence", "None", "Other",
                "<15", "15-18", "18-19.5", "19.5+"));
        allowed.addAll(Arrays.asList(Buckets.labels()));

        for (final Map.Entry<String, String> entry : MetricsCatalog.preview(registry).entrySet()) {
            for (final String token : entry.getValue().split("[,= |]")) {
                if (!token.isEmpty()) {
                    assertTrue(allowed.contains(token), entry.getKey() + " produced '" + token + "'");
                }
            }
        }
    }
}
