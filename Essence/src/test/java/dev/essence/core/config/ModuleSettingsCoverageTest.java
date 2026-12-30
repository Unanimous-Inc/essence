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

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The other direction of the settings-screen sweep: every key a module's config section carries must be either an
 * editable row on that module's settings screen or a key documented as read-only with its reason.
 *
 * <p>The case reads the shipped {@code config.yml} resource itself rather than a loaded plugin, so it fails on the
 * file a server actually receives and needs no server to answer.</p>
 */
public class ModuleSettingsCoverageTest {

    private static final List<String> MODULES = Arrays.asList("mobstack", "npcs", "mobs");

    @Test
    public void everyShippedConfigKeyIsReachableFromAModuleSettingsScreen() {
        final YamlConfiguration shipped = shippedConfig();
        final List<String> missing = new ArrayList<>();
        for (final String moduleId : MODULES) {
            for (final String key : leafPaths(shipped, moduleId)) {
                if (!ModuleSettingChecks.lists(moduleId, key)
                        && ModuleSettingChecks.readOnlyReason(moduleId, key) == null) {
                    missing.add(key);
                }
            }
        }
        assertTrue(missing.isEmpty(),
                "these " + MODULES + " config keys are read by their module but no settings screen shows them and "
                        + "no read-only reason documents them: " + missing);
    }

    @Test
    public void everyScreenKeyIsShippedInTheConfigFile() {
        final YamlConfiguration shipped = shippedConfig();
        final List<String> absent = new ArrayList<>();
        for (final String moduleId : MODULES) {
            for (final String key : ModuleSettingChecks.keys(moduleId)) {
                final String path = ModuleSettingChecks.path(moduleId, key);
                if (!shipped.isSet(path)) {
                    absent.add(path);
                }
            }
        }
        assertTrue(absent.isEmpty(),
                "these " + MODULES + " settings screen keys are not in the shipped config.yml: " + absent);
    }

    @Test
    public void theDynamicMobstackTablesAreDocumentedReadOnlyWithAReason() {
        final List<String> dynamic = Arrays.asList(
                "mobstack.spawner.drops.ZOMBIE",
                "mobstack.spawner.economy.money-per-kill.ZOMBIE",
                "mobstack.spawner.economy.xp.ZOMBIE",
                "mobstack.spawner.worlds.world",
                "mobstack.spawner.regions.lobby.min-x",
                "mobstack.spawner.obtaining.shop.per-type.ZOMBIE");
        for (final String key : dynamic) {
            assertTrue(ModuleSettingChecks.readOnlyReason("mobstack", key) != null,
                    "'" + key + "' is a mobstack table the module reads, so it must carry a read-only reason");
            assertTrue(!ModuleSettingChecks.lists("mobstack", key),
                    "'" + key + "' is a dynamic table, not a single editable row");
        }
    }

    @Test
    public void everyReadOnlyEntryNamesAReasonUnderItsOwnModule() {
        for (final Map.Entry<String, String> entry : ModuleSettingChecks.readOnly("mobstack").entrySet()) {
            assertTrue(entry.getKey().startsWith("mobstack."),
                    "a read-only pattern has to be a full path under its module: " + entry.getKey());
            assertTrue(entry.getValue() != null && !entry.getValue().trim().isEmpty(),
                    "'" + entry.getKey() + "' is listed read-only without a reason");
        }
    }

    private static List<String> leafPaths(final YamlConfiguration shipped, final String section) {
        final List<String> leaves = new ArrayList<>();
        final ConfigurationSection root = shipped.getConfigurationSection(section);
        assertNotNull(root, "the shipped config.yml is missing the '" + section + "' section");
        for (final String key : root.getKeys(true)) {
            if (!root.isConfigurationSection(key)) {
                leaves.add(section + "." + key);
            }
        }
        return leaves;
    }

    private static YamlConfiguration shippedConfig() {
        final InputStream stream = ModuleSettingsCoverageTest.class.getResourceAsStream("/config.yml");
        assertNotNull(stream, "the packaged config.yml is not on the test classpath, so this case could not read the "
                + "file a server actually receives");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }
}
