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
package dev.essence.core.config;

import dev.essence.core.npcs.Npcs;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code config.yml} keys each module's settings screen offers, keyed by the module id, and the values each one
 * accepts.
 *
 * <p>The screen edits one key at a time through the config editor, so a row's id is the key under the module's own
 * section and {@link #path(String, String)} turns it into the path the editor writes. A value that is not what the
 * key's {@link Kind} accepts is refused by {@link #problemsIn} before the draft reaches the disk.</p>
 */
public final class ModuleSettingChecks {

    /** What a setting accepts, and the words a refusal names it with. */
    public enum Kind {
        PERCENT("a percent from 0 to 100", 0, 100, true),
        LOTS("a whole number of lots from 1", 1, Integer.MAX_VALUE, false),
        PRICE("a price from 0", 0, Double.MAX_VALUE, true),
        HOURS("a number of hours from 1", 1, Integer.MAX_VALUE, true),
        SECONDS("a number of seconds from 0", 0, Integer.MAX_VALUE, false),
        SPACING("a line spacing from 0.05 to 10", 0.05, 10, true),
        COUNT("a whole number from 1", 1, Integer.MAX_VALUE, false),
        REFRESH("a number of seconds from 0 to 3600", 0, 3600, false),
        MILLIS("a number of milliseconds from 0", 0, Integer.MAX_VALUE, false),
        ENTITY("a spawnable entity type", 0, 0, false),
        WHOLE_HOURS("a whole number of hours from 1", 1, Integer.MAX_VALUE, false),
        PAGE("a whole number from 1 to 100", 1, 100, false),
        SECONDS_FROM_ONE("a number of seconds from 1", 1, Integer.MAX_VALUE, false),
        TOGGLE("true or false", 0, 0, false);

        private final String description;
        private final double min;
        private final double max;
        private final boolean fraction;

        Kind(final String description, final double min, final double max, final boolean fraction) {
            this.description = description;
            this.min = min;
            this.max = max;
            this.fraction = fraction;
        }

        /** How a refusal names the value this kind accepts. */
        public String description() {
            return this.description;
        }

        /**
         * Whether a value is one this kind accepts.
         *
         * @param raw the value written
         * @return true when the value reads as this kind
         */
        public boolean accepts(final Object raw) {
            if (this == TOGGLE) {
                final String value = String.valueOf(raw).trim();
                return "true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value);
            }
            if (this == ENTITY) {
                return Npcs.isValidType(String.valueOf(raw));
            }
            final BigDecimal number;
            try {
                number = new BigDecimal(String.valueOf(raw).trim());
            } catch (final NumberFormatException notANumber) {
                return false;
            }
            if (!this.fraction && number.stripTrailingZeros().scale() > 0) {
                return false;
            }
            return number.doubleValue() >= this.min && number.doubleValue() <= this.max;
        }
    }

    private static final Map<String, List<String>> KEYS = buildKeys();
    private static final Map<String, Kind> KINDS = buildKinds();

    private ModuleSettingChecks() {
    }

    private static Map<String, List<String>> buildKeys() {
        final Map<String, List<String>> keys = new LinkedHashMap<>();
        keys.put("auction-house", Collections.unmodifiableList(Arrays.asList(
                "max-lots-per-player", "listing-fee-percent", "sale-tax-percent",
                "default-duration-hours", "expire-check-seconds")));
        keys.put("chest-shops", Collections.unmodifiableList(Arrays.asList(
                "tax-percent", "min-price", "max-price")));
        keys.put("market", Collections.unmodifiableList(Arrays.asList(
                "max-lots-per-player", "listing-fee-percent", "tax-percent",
                "default-duration-hours", "expire-check-seconds", "buy-cooldown-seconds")));
        keys.put("holograms", Collections.unmodifiableList(Arrays.asList(
                "line-spacing", "max-lines", "refresh-seconds")));
        keys.put("npcs", Collections.unmodifiableList(Arrays.asList("default-type", "click-cooldown-ms")));
        keys.put("quests", Collections.unmodifiableList(Arrays.asList("announce-achievements")));
        keys.put("blocklog", Collections.unmodifiableList(Arrays.asList(
                "max-entries", "retention-hours", "lookup-limit", "confirm-seconds")));
        return Collections.unmodifiableMap(keys);
    }

    private static Map<String, Kind> buildKinds() {
        final Map<String, Kind> kinds = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> module : KEYS.entrySet()) {
            for (final String key : module.getValue()) {
                kinds.put(module.getKey() + "." + key, kindOf(module.getKey(), key));
            }
        }
        return Collections.unmodifiableMap(kinds);
    }

    private static Kind kindOf(final String moduleId, final String key) {
        if ("holograms".equals(moduleId)) {
            if ("line-spacing".equals(key)) {
                return Kind.SPACING;
            }
            return "max-lines".equals(key) ? Kind.COUNT : Kind.REFRESH;
        }
        if ("npcs".equals(moduleId)) {
            return "default-type".equals(key) ? Kind.ENTITY : Kind.MILLIS;
        }
        if ("quests".equals(moduleId)) {
            return Kind.TOGGLE;
        }
        if ("blocklog".equals(moduleId)) {
            if ("max-entries".equals(key)) {
                return Kind.COUNT;
            }
            if ("retention-hours".equals(key)) {
                return Kind.WHOLE_HOURS;
            }
            return "lookup-limit".equals(key) ? Kind.PAGE : Kind.SECONDS_FROM_ONE;
        }
        if (key.endsWith("-percent")) {
            return Kind.PERCENT;
        }
        if (key.startsWith("max-lots")) {
            return Kind.LOTS;
        }
        if (key.endsWith("-hours")) {
            return Kind.HOURS;
        }
        if (key.endsWith("-price")) {
            return Kind.PRICE;
        }
        return Kind.SECONDS;
    }

    /**
     * Whether a module has a settings screen.
     *
     * @param moduleId the module id under {@code modules:}
     * @return true when the modules screen offers it a right-click settings page
     */
    public static boolean has(final String moduleId) {
        return moduleId != null && KEYS.containsKey(moduleId);
    }

    /**
     * The keys a module's settings screen offers, in screen order.
     *
     * @param moduleId the module id under {@code modules:}
     * @return the keys, empty for a module without a screen
     */
    public static List<String> keys(final String moduleId) {
        final List<String> keys = moduleId == null ? null : KEYS.get(moduleId);
        return keys == null ? Collections.<String>emptyList() : keys;
    }

    /**
     * The full config path of one key on a module's screen.
     *
     * @param moduleId the module id under {@code modules:}
     * @param key the key under the module's own section
     * @return the path the config editor writes
     */
    public static String path(final String moduleId, final String key) {
        return moduleId + "." + key;
    }

    /**
     * Whether a value is one the module setting at this path accepts.
     *
     * @param path the full config path, {@code <module>.<key>}
     * @param value the value being written
     * @return true when the path is one this class checks and takes the value
     */
    public static boolean accepts(final String path, final Object value) {
        final Kind kind = KINDS.get(path);
        return kind != null && kind.accepts(value);
    }

    /**
     * The values a candidate config holds that a module settings key cannot take.
     *
     * @param candidate the config read from the draft
     * @param file the file the draft will be written to
     * @return one problem per key whose value is not what the key accepts
     */
    public static List<ConfigProblem> problemsIn(final CommentedConfigurationNode candidate, final File file) {
        final List<ConfigProblem> problems = new ArrayList<>();
        for (final Map.Entry<String, Kind> entry : KINDS.entrySet()) {
            final CommentedConfigurationNode node = candidate.node(entry.getKey().split("\\."));
            if (node.virtual() || node.raw() == null) {
                continue;
            }
            if (!entry.getValue().accepts(node.raw())) {
                problems.add(ConfigProblem.of(file, entry.getKey(), entry.getValue().description(),
                        ConfigNodes.describe(node)));
            }
        }
        return problems;
    }
}
