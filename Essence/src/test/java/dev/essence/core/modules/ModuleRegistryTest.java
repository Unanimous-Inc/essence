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
package dev.essence.core.modules;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the registry against the two files it is the mirror of: every {@code plugin.yml} command is owned by exactly
 * one module, and every module has a documented {@code modules.<id>.enabled} switch in the shipped {@code config.yml}.
 *
 * <p>A new module that adds itself to {@link CoreModule} without adding its commands to the enum fails the first case,
 * and one that forgets the shipped config fails the second, so the toggle and the documentation cannot drift apart
 * without a red build.</p>
 */
public class ModuleRegistryTest {

    /**
     * The modules whose shipped {@code modules.<id>.enabled} is false, each with the reason it ships closed: a
     * listener that binds a port stays off until the owner configures it and turns it on.
     */
    private static final Map<String, String> SHIPS_OFF = Collections.singletonMap(
            "voting", "the vote listener binds a port, so it ships closed until the owner sets a token");

    private static YamlConfiguration resource(final String name) {
        final InputStream stream = ModuleRegistryTest.class.getResourceAsStream(name);
        assertNotNull(stream, "the test classpath has no " + name);
        return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    private static CommentedConfigurationNode nodeFrom(final String yaml, final Path dir) throws IOException {
        final Path file = dir.resolve("config.yml");
        Files.write(file, yaml.getBytes(StandardCharsets.UTF_8));
        return YamlConfigurationLoader.builder().file(file.toFile()).build().load();
    }

    @Test
    public void everyDeclaredCommandIsOwnedByExactlyOneModule() {
        final ModuleRegistry registry = new ModuleRegistry();
        final ConfigurationSection commands = resource("/plugin.yml").getConfigurationSection("commands");
        assertNotNull(commands, "plugin.yml declares no commands section");

        final Map<String, String> seen = new HashMap<>();
        for (final String command : commands.getKeys(false)) {
            if ("essence".equals(command)) {
                assertNull(registry.commandOwner(command),
                        "/essence is core plumbing and must not belong to a toggleable module");
                continue;
            }
            final String owner = registry.commandOwner(command);
            assertNotNull(owner, "/" + command + " is declared in plugin.yml but no module owns it");
            final String previous = seen.put(command, owner);
            assertNull(previous, "/" + command + " is owned by both " + previous + " and " + owner);
            assertTrue(registry.isCommandEnabled(command), "/" + command + " should be enabled by default");
        }

        final Set<String> declared = new HashSet<>(commands.getKeys(false));
        for (final FeatureModule module : registry.modules()) {
            for (final String command : module.commands()) {
                assertTrue(declared.contains(command), "module " + module.id() + " owns /" + command
                        + " but plugin.yml declares no such command");
            }
        }
    }

    @Test
    public void everyModuleHasAnEnabledEntryInTheShippedConfig() {
        final ModuleRegistry registry = new ModuleRegistry();
        final ConfigurationSection modules = resource("/config.yml").getConfigurationSection("modules");
        assertNotNull(modules, "the shipped config.yml has no modules section");

        final Set<String> offInConfig = new HashSet<>();
        for (final FeatureModule module : registry.modules()) {
            final ConfigurationSection entry = modules.getConfigurationSection(module.id());
            assertNotNull(entry, "the shipped config.yml does not document modules." + module.id());
            assertTrue(entry.contains("enabled"), "modules." + module.id() + " has no enabled switch");
            if (entry.getBoolean("enabled")) {
                assertFalse(SHIPS_OFF.containsKey(module.id()),
                        "modules." + module.id() + ".enabled ships as true but SHIPS_OFF says it stays closed: "
                                + SHIPS_OFF.get(module.id()));
            } else {
                assertTrue(SHIPS_OFF.containsKey(module.id()),
                        "modules." + module.id() + ".enabled ships as false without a documented reason: list it "
                                + "in SHIPS_OFF only when it opens a socket or must stay closed");
                offInConfig.add(module.id());
            }
        }
        assertEquals(SHIPS_OFF.keySet(), offInConfig,
                "SHIPS_OFF must name exactly the modules whose shipped entry is false");
        for (final String id : modules.getKeys(false)) {
            boolean known = false;
            for (final FeatureModule module : registry.modules()) {
                if (module.id().equals(id)) {
                    known = true;
                    break;
                }
            }
            assertTrue(known, "config.yml documents modules." + id + " but no such module is registered");
        }
    }

    @Test
    public void aModuleMissingFromTheConfigIsEnabled() {
        final ModuleRegistry registry = new ModuleRegistry();
        // A null root is what a config with no modules section hands the registry: every module keeps its default.
        registry.load(null);

        assertTrue(registry.isEnabled(CoreModule.HOMES));
        assertTrue(registry.isCommandEnabled("home"));
        assertTrue(registry.disabledCommands().isEmpty());
    }

    @Test
    public void aDisabledModuleMarksItsCommandsUnavailable(@TempDir final Path dir) throws IOException {
        final CommentedConfigurationNode root = nodeFrom("modules:\n  homes:\n    enabled: false\n", dir);

        final ModuleRegistry registry = new ModuleRegistry();
        registry.load(root);

        assertFalse(registry.isEnabled(CoreModule.HOMES), "homes should be off");
        assertFalse(registry.isCommandEnabled("home"), "/home belongs to the disabled homes module");
        assertTrue(registry.disabledCommands().contains("home"));
        assertTrue(registry.disabledCommands().contains("sethome"));
        assertTrue(registry.isEnabled(CoreModule.WARPS), "a module the file does not mention stays enabled");
        assertTrue(registry.isCommandEnabled("warp"));
        assertTrue(registry.isCommandEnabled("essence"), "/essence is core and cannot be disabled");
    }

    @Test
    public void anEntryThatIsNotABooleanLeavesTheModuleEnabled(@TempDir final Path dir) throws IOException {
        final CommentedConfigurationNode root = nodeFrom("modules:\n  homes:\n    enabled: 'sometimes'\n", dir);

        final ModuleRegistry registry = new ModuleRegistry();
        registry.load(root);

        assertTrue(registry.isEnabled(CoreModule.HOMES),
                "a typo must not switch a module off by accident: the default is the behaviour the server had");
        assertTrue(registry.isCommandEnabled("home"));
    }

    @Test
    public void anUnknownModuleIdIsEnabledSoUnownedCommandsStillRun() {
        final ModuleRegistry registry = new ModuleRegistry();

        assertTrue(registry.isEnabled("no-such-module"));
        assertTrue(registry.isCommandEnabled("some-other-plugins-command"));
        assertNull(registry.commandOwner("some-other-plugins-command"));
        assertEquals(0, registry.disabledCommands().size());
    }
}
