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

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code config.yml} keys each module's settings screen offers, keyed by the module id.
 *
 * <p>The screen edits one key at a time through the config editor, so a row's id is the key under the module's own
 * section and {@link #path(String, String)} turns it into the path the editor writes.</p>
 */
public final class ModuleSettings {

    private static final Map<String, List<String>> KEYS = buildKeys();

    private ModuleSettings() {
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
        return Collections.unmodifiableMap(keys);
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
}
