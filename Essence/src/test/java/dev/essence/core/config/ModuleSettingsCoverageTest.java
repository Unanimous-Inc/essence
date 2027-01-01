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
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The other direction of the settings-screen sweep: every key a module's config section carries must be either an
 * editable row on that module's settings screen or a key documented as read-only with its reason.
 *
 * <p>The case reads the shipped {@code config.yml} resource itself rather than a loaded plugin, so it fails on the
 * file a server actually receives and needs no server to answer.</p>
 */
public class ModuleSettingsCoverageTest {

    private static final Map<String, String> SECTIONS = sections();

    private static Map<String, String> sections() {
        final Map<String, String> sections = new LinkedHashMap<>();
        sections.put("warps", "warps");
        sections.put("auction-house", "auction-house");
        sections.put("chest-shops", "chest-shops");
        sections.put("market", "market");
        sections.put("punishments", "punishments");
        sections.put("mobstack", "mobstack");
        sections.put("trade", "trade");
        sections.put("warnings", "warnings");
        sections.put("chat", "chat");
        sections.put("mail", "mail");
        sections.put("death", "death");
        sections.put("backup", "backup");
        sections.put("holograms", "holograms");
        sections.put("npcs", "npcs");
        sections.put("stats", "stats");
        sections.put("cmdstats", "cmdstats");
        sections.put("rewards", "rewards");
        sections.put("claims", "claims");
        sections.put("crates", "crates");
        sections.put("enchants", "enchants");
        sections.put("reports", "reports");
        sections.put("timedranks", "timedranks");
        sections.put("blocklog", "blocklog");
        sections.put("quests", "quests");
        sections.put("tickets", "tickets");
        sections.put("taxing", "taxing");
        sections.put("banks", "banks");
        sections.put("anticheat", "anticheat");
        sections.put("selectors", "selectors");
        sections.put("protect", "protect");
        sections.put("items", "item-factory");
        sections.put("channels", "chat.channels");
        sections.put("statusapi", "statusapi");
        return Collections.unmodifiableMap(sections);
    }

    @Test
    public void everyShippedConfigKeyIsReachableFromAModuleSettingsScreen() {
        final YamlConfiguration shipped = shippedConfig();
        final List<String> missing = new ArrayList<>();
        for (final Map.Entry<String, String> section : SECTIONS.entrySet()) {
            for (final String key : leafPaths(shipped, section.getValue())) {
                if (!covered(section.getKey(), key)) {
                    missing.add(key);
                }
            }
        }
        assertTrue(missing.isEmpty(),
                "these " + SECTIONS.keySet() + " config keys are read by their module but no settings screen shows "
                        + "them and no read-only reason documents them: " + missing);
    }

    @Test
    public void everyConfigSectionModuleHasASettingsScreen() {
        for (final String moduleId : SECTIONS.keySet()) {
            assertTrue(ModuleSettingChecks.modules().contains(moduleId),
                    moduleId + " reads a config section but is not a known settings screen module");
        }
    }

    private static boolean covered(final String moduleId, final String key) {
        if (ModuleSettingChecks.readOnlyReason(moduleId, key) != null) {
            return true;
        }
        for (final String screen : SECTIONS.keySet()) {
            if (ModuleSettingChecks.lists(screen, key)) {
                return true;
            }
        }
        return ModuleSettingChecks.lists("antibuild", key);
    }

    @Test
    public void anInventedKeyIsNotCoveredByACatchAllScreen() {
        assertFalse(covered("mobstack", "mobstack.spawner.not-a-setting"),
                "an invented mobstack key must not be reported as covered by a catch-all screen");
        assertFalse(covered("chat", "chat.not-a-setting"),
                "an invented chat key must not be reported as covered by a catch-all screen");
    }

    @Test
    public void everyScreenKeyIsShippedInTheConfigFile() {
        final YamlConfiguration shipped = shippedConfig();
        final List<String> absent = new ArrayList<>();
        for (final String moduleId : ModuleSettingChecks.modules()) {
            for (final String key : ModuleSettingChecks.keys(moduleId)) {
                final String path = ModuleSettingChecks.path(moduleId, key);
                if (!shipped.isSet(path)) {
                    absent.add(path);
                }
            }
        }
        assertTrue(absent.isEmpty(),
                "these settings screen keys are not in the shipped config.yml: " + absent);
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
        for (final String moduleId : ModuleSettingChecks.modules()) {
            for (final Map.Entry<String, String> entry : ModuleSettingChecks.readOnly(moduleId).entrySet()) {
                assertTrue(entry.getKey().startsWith(moduleId + "."),
                        "a read-only pattern has to be a full path under its module: " + entry.getKey());
                assertTrue(entry.getValue() != null && !entry.getValue().trim().isEmpty(),
                        "'" + entry.getKey() + "' is listed read-only without a reason");
            }
        }
    }

    @Test
    public void theJailScreenKeysKeepTheirTopLevelConfigPaths() {
        assertEquals("jail-online-time", ModuleSettingChecks.path("jails", "online-time"),
                "the jail online-time row must edit the top-level jail-online-time key");
        assertEquals("teleport-when-freed", ModuleSettingChecks.path("jails", "teleport-when-freed"),
                "the jail release row must edit the top-level teleport-when-freed key");
        assertTrue(ModuleSettingChecks.lists("jails", "jail-online-time"),
                "the jail screen must list jail-online-time");
        assertTrue(ModuleSettingChecks.lists("jails", "teleport-when-freed"),
                "the jail screen must list teleport-when-freed");
    }

    @Test
    public void theWidenedModulesDocumentTheirTablesReadOnly() {
        final List<String> tables = Arrays.asList(
                "rewards.multipliers.default",
                "chat.format",
                "chat.format.normal",
                "chat.group-formats",
                "chat.group-formats.admins",
                "chat.world-aliases",
                "chat.world-aliases.plots",
                "protect.alert.on-placement",
                "protect.blacklist.placement");
        for (final String key : tables) {
            final String moduleId = key.substring(0, key.indexOf('.'));
            assertTrue(ModuleSettingChecks.readOnlyReason(moduleId, key) != null,
                    "'" + key + "' is a table the module reads, so it must carry a read-only reason");
        }
    }

    @Test
    public void fractionalStackSpeedAndOtherNumericRefusalsNameTheRightRange() {
        assertEquals("module-bad-whole-percent",
                ModuleSettingChecks.refusalKey("mobstack", "spawner.stack-speed-percent", "12.5"),
                "a fractional stack speed percent must be refused as a whole percent");
        assertNull(ModuleSettingChecks.refusalKey("mobstack", "spawner.stack-speed-percent", "12"),
                "a whole stack speed percent must be accepted");
        assertEquals("module-bad-whole-percent",
                ModuleSettingChecks.refusalKey("mobstack", "spawner.stack-speed-percent", "100e2147483647"),
                "an overflowing whole percent must be refused rather than throw");

        assertEquals("module-bad-count-zero",
                ModuleSettingChecks.refusalKey("mobstack", "spawner.max-mobs", "-1"),
                "max-mobs below zero must be refused as a whole number of zero or more");
        assertEquals("module-bad-price",
                ModuleSettingChecks.refusalKey("mobstack", "spawner.obtaining.shop.price", "-0.5"),
                "a negative shop price must be refused as a number of zero or more");
        assertNull(ModuleSettingChecks.refusalKey("mobstack", "spawner.obtaining.shop.price", "2.5"),
                "a fractional shop price must be accepted");
    }

    @Test
    public void anUntouchedHandEditedValueDoesNotBlockAnUnrelatedSave(@TempDir final Path dir) throws IOException {
        final String current = "mobstack:\n"
                + "  spawner:\n"
                + "    stack-min-interval: 80000\n"
                + "    stack-speed-percent: 150\n"
                + "    stack-name-format: ''\n";
        final String candidate = "mobstack:\n"
                + "  max-stack: 25\n"
                + "  spawner:\n"
                + "    stack-min-interval: 80000\n"
                + "    stack-speed-percent: 150\n"
                + "    stack-name-format: ''\n";
        final List<ConfigProblem> problems = ModuleSettingChecks.problemsIn(
                nodeFrom(candidate, dir.resolve("candidate")), nodeFrom(current, dir.resolve("current")),
                new File("config.yml"));
        assertTrue(problems.isEmpty(),
                "an untouched hand-edited value blocked an unrelated save: " + problems);
    }

    @Test
    public void aChangedOutOfRangeValueIsStillReported(@TempDir final Path dir) throws IOException {
        final String current = "mobstack:\n  spawner:\n    stack-min-interval: 20\n";
        final String candidate = "mobstack:\n  spawner:\n    stack-min-interval: 80000\n";
        final List<ConfigProblem> problems = ModuleSettingChecks.problemsIn(
                nodeFrom(candidate, dir.resolve("candidate")), nodeFrom(current, dir.resolve("current")),
                new File("config.yml"));
        assertEquals(1, problems.size(), "the changed value must be reported: " + problems);
        assertEquals("mobstack.spawner.stack-min-interval", problems.get(0).key());
    }

    @Test
    public void anUntouchedInvalidGeoipValueDoesNotBlockAnUnrelatedSave(@TempDir final Path dir) throws IOException {
        final String geoip = "database:\n"
                + "  update:\n"
                + "    by-every-x-days: -1\n"
                + "show-on-login: true\n";
        final String edited = "database:\n"
                + "  update:\n"
                + "    by-every-x-days: -1\n"
                + "show-on-login: false\n";
        final List<ConfigProblem> untouched = ModuleSettingChecks.problemsIn(
                nodeFrom(edited, dir.resolve("candidate")), nodeFrom(geoip, dir.resolve("current")),
                new File("geoip.yml"));
        assertTrue(untouched.isEmpty(), "an untouched hand-edited geoip value blocked a save: " + untouched);

        final String changed = "database:\n"
                + "  update:\n"
                + "    by-every-x-days: -1\n"
                + "show-on-login: true\n";
        final List<ConfigProblem> reported = ModuleSettingChecks.problemsIn(
                nodeFrom(changed, dir.resolve("changed")), nodeFrom("show-on-login: true\n", dir.resolve("other")),
                new File("geoip.yml"));
        assertEquals(1, reported.size(), "a changed out-of-range geoip interval must be reported: " + reported);
        assertEquals("database.update.by-every-x-days", reported.get(0).key());
    }

    @Test
    public void aHostThatIsNotAnAddressIsRefused(@TempDir final Path dir) throws IOException {
        final List<ConfigProblem> impossible = ModuleSettingChecks.problemsIn(
                nodeFrom("statusapi:\n  host: 999.999.999.999\n", dir.resolve("candidate")), null,
                new File("config.yml"));
        assertEquals(1, impossible.size(), "an impossible address must be refused: " + impossible);
        assertEquals("statusapi.host", impossible.get(0).key());
        for (final String host : new String[] {"127.0.0.1", "localhost", "0.0.0.0", "::1", "play.example.org"}) {
            assertTrue(ModuleSettingChecks.problemsIn(
                    nodeFrom("statusapi:\n  host: " + host + "\n", dir.resolve("ok")), null,
                    new File("config.yml")).isEmpty(), "a bindable host must be accepted: " + host);
        }
    }

    @Test
    public void theGeoipLicenceKeyAndDownloadLinksStayOutOfTheMenus() {
        assertTrue(ModuleSettingChecks.hidden("geoip.yml", "database.license-key"),
                "the licence key must not be listed in a menu");
        assertTrue(ModuleSettingChecks.hidden("geoip.yml", "database.download-url"),
                "a download link must not be listed in a menu");
        assertTrue(ModuleSettingChecks.hidden("geoip.yml", "database.download-url-city"),
                "the city download link must not be listed in a menu");
        assertFalse(ModuleSettingChecks.hidden("geoip.yml", "show-on-login"),
                "a setting the geoip screen edits must stay listed");
        assertFalse(ModuleSettingChecks.hidden("config.yml", "database.license-key"),
                "another file's key of the same name is not hidden");
    }

    @Test
    public void aSparklineLongerThanTheLimitIsRefused(@TempDir final Path dir) throws IOException {
        final List<ConfigProblem> problems = ModuleSettingChecks.problemsIn(
                nodeFrom("statusapi:\n  sparkline-capacity: 2147483647\n", dir.resolve("candidate")), null,
                new File("config.yml"));
        assertEquals(1, problems.size(),
                "a capacity that would allocate a huge array must be refused: " + problems);
        assertEquals("statusapi.sparkline-capacity", problems.get(0).key());
    }

    private static CommentedConfigurationNode nodeFrom(final String yaml, final Path dir) throws IOException {
        Files.createDirectories(dir);
        final Path file = dir.resolve("config.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return YamlConfigurationLoader.builder().file(file.toFile()).build().load();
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
