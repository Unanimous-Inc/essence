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
package dev.essence.core.xmpp;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audit of the shipped EssenceXMPP config template against the keys {@code XMPPManager} reads.
 *
 * <p>A key the code reads but the shipped template omits is invisible to an operator and silently falls back to a
 * constant in the source. The case walks the file and names any missing key; keys deliberately left commented out in
 * the template are listed with their reason below.</p>
 */
public class ShippedXmppConfigKeyAuditTest {

    private static final List<String> CONFIG_KEYS = Arrays.asList(
            "xmpp.server",
            "xmpp.user",
            "xmpp.password",
            "debug",
            "log-enabled",
            "ignore-lag-messages",
            "log-level",
            "log-users",
            "op-users"
    );

    private static final Map<String, String> CONFIG_EXCLUSIONS = exclusions(
            "xmpp.port|optional override shipped commented out; the code falls back to 5222",
            "xmpp.servicename|optional override shipped commented out; the code falls back to xmpp.server",
            "xmpp.sasl-enabled|optional override shipped commented out; the code falls back to false",
            "xmpp.require-server-tls|optional override shipped commented out; the code falls back to false"
    );

    @Test
    public void everyKeyTheXmppManagerReadsIsShippedOrExcluded() {
        final Map<String, Object> shipped = shipped();
        final List<String> missing = new ArrayList<>();
        for (final String key : CONFIG_KEYS) {
            if (!contains(shipped, key) && !CONFIG_EXCLUSIONS.containsKey(key)) {
                missing.add(key);
            }
        }
        assertTrue(missing.isEmpty(),
                "these EssenceXMPP config.yml keys are read by the code but absent from the shipped file: " + missing);
    }

    @Test
    public void everyExclusionNamesAReasonAndIsNotShipped() {
        final Map<String, Object> shipped = shipped();
        for (final Map.Entry<String, String> entry : CONFIG_EXCLUSIONS.entrySet()) {
            assertTrue(entry.getValue() != null && !entry.getValue().trim().isEmpty(),
                    "'" + entry.getKey() + "' is listed as an exclusion without a reason");
            assertFalse(contains(shipped, entry.getKey()),
                    "'" + entry.getKey() + "' is now present in the shipped config.yml; remove it from the exclusion "
                            + "list so the test watches it again");
        }
    }

    @Test
    public void theLagLineSwitchShipsWithTheCodeDefault() {
        final Map<String, Object> shipped = shipped();
        assertEquals(Boolean.TRUE, value(shipped, "ignore-lag-messages"),
                "ignore-lag-messages must ship true because the code's fallback skips the exact legacy lag line");
    }

    private static Map<String, Object> shipped() {
        final String[] candidates = {"src/main/resources/config.yml", "EssenceXMPP/src/main/resources/config.yml",
            "../EssenceXMPP/src/main/resources/config.yml"};
        for (final String candidate : candidates) {
            final Path path = Paths.get(candidate);
            if (Files.isRegularFile(path)) {
                return load(path);
            }
        }
        throw new AssertionError("the shipped resource EssenceXMPP/config.yml was not found from "
                + Paths.get("").toAbsolutePath());
    }

    private static Map<String, Object> load(final Path path) {
        final Object loaded;
        try (final InputStream stream = Files.newInputStream(path)) {
            loaded = new Yaml().load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (final IOException failure) {
            throw new AssertionError("could not read the shipped resource " + path, failure);
        }
        assertTrue(loaded instanceof Map, "the shipped resource " + path + " did not parse as a YAML map");
        @SuppressWarnings("unchecked")
        final Map<String, Object> map = (Map<String, Object>) loaded;
        return map;
    }

    private static boolean contains(final Map<String, Object> root, final String path) {
        Object current = root;
        for (final String segment : path.split("\\.")) {
            if (!(current instanceof Map)) {
                return false;
            }
            final Map<?, ?> map = (Map<?, ?>) current;
            if (!map.containsKey(segment)) {
                return false;
            }
            current = map.get(segment);
        }
        return true;
    }

    private static Object value(final Map<String, Object> root, final String path) {
        Object current = root;
        for (final String segment : path.split("\\.")) {
            assertTrue(current instanceof Map, "path " + path + " stops at a non-map before '" + segment + "'");
            final Map<?, ?> map = (Map<?, ?>) current;
            assertTrue(map.containsKey(segment), "path " + path + " is missing '" + segment + "'");
            current = map.get(segment);
        }
        return current;
    }

    private static Map<String, String> exclusions(final String... entries) {
        final Map<String, String> map = new LinkedHashMap<>();
        for (final String entry : entries) {
            final int separator = entry.indexOf('|');
            if (separator <= 0) {
                throw new IllegalArgumentException("an exclusion entry must be 'key|reason': " + entry);
            }
            map.put(entry.substring(0, separator), entry.substring(separator + 1));
        }
        return map;
    }
}
