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
package dev.essence.core.holograms;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the floating-text hologram module: a hologram read from {@code holograms.yml} renders one invisible, named
 * armor stand per line; the command creates, edits, permission-gates and deletes one; a player without the hologram's
 * permission does not see it; and the {@code modules.holograms.enabled} switch keeps every stand out of the world
 * while it is off.
 *
 * <p>One plugin load for the class, because a plugin startup is the binding constraint of the suite; each case writes
 * the files it needs and the fixture restores the shipped config and an empty holograms file afterwards.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HologramModuleTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("hologramworld");
        this.shippedConfig = readConfigFile();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        try {
            Files.deleteIfExists(hologramsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear holograms.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void aHologramInTheFileIsRenderedOnReload() {
        writeHolograms("holograms:\n"
                + "  welcome:\n"
                + "    world: hologramworld\n"
                + "    x: 0.5\n"
                + "    y: 64.0\n"
                + "    z: 0.5\n"
                + "    lines:\n"
                + "      - '&6Welcome'\n"
                + "      - '&7Second line'\n");

        this.ess.reload();

        final List<ArmorStand> stands = stands();
        assertEquals(2, stands.size(),
                "a hologram with two lines in holograms.yml rendered " + stands.size() + " armor stands after reload");
        final List<ArmorStand> ordered = topDown(stands);
        assertEquals(FormatUtil.replaceFormat("&6Welcome"), ordered.get(0).getCustomName(),
                "the first line should be the top stand, with its colour code translated");
        assertEquals(FormatUtil.replaceFormat("&7Second line"), ordered.get(1).getCustomName(),
                "the second line should sit under the first");
        assertEquals(0.25D, ordered.get(0).getLocation().getY() - ordered.get(1).getLocation().getY(), 0.001D,
                "the default line spacing is 0.25 blocks between stacked lines");
    }

    @Test
    public void theCommandCreatesEditsAndDeletesAHologram() {
        final PlayerMock builder = this.server.addPlayer("holo_builder");
        builder.teleport(new Location(this.world, 1.5D, 64.0D, 1.5D));
        this.attachments.add(builder.addAttachment(this.ess, "essence.hologram", true));
        this.attachments.add(builder.addAttachment(this.ess, "essence.hologram.admin", true));
        Essence.TESTING = false;
        try {
            dispatch(builder, "hologram create shop Hello world");
            assertEquals(1, stands().size(), "/hologram create did not spawn the hologram's line");
            assertEquals("Hello world", stands().get(0).getCustomName(), "the created line reads the wrong text");
            assertTrue(readHologramFile().contains("shop"), "the created hologram was not written to holograms.yml");

            dispatch(builder, "hologram addline shop Second line");
            assertEquals(2, stands().size(), "/hologram addline did not add a stand");

            dispatch(builder, "hologram setline shop 1 Edited line");
            assertEquals("Edited line", topDown(stands()).get(0).getCustomName(),
                    "/hologram setline did not re-render line 1");

            dispatch(builder, "hologram permission shop essence.holograms.vip");
            assertTrue(readHologramFile().contains("essence.holograms.vip"),
                    "the per-hologram permission was not stored in holograms.yml");

            dispatch(builder, "hologram delete shop");
            assertEquals(0, stands().size(), "/hologram delete left the hologram's stand in the world");
            assertFalse(readHologramFile().contains("shop"), "the deleted hologram is still in holograms.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void placeholdersAndHexColoursAreRendered() {
        this.server.addPlayer("holo_placeholder");
        writeHolograms("holograms:\n"
                + "  placeholders:\n"
                + "    world: hologramworld\n"
                + "    x: 0.5\n"
                + "    y: 72.0\n"
                + "    z: 0.5\n"
                + "    lines:\n"
                + "      - 'Online: %online% of %max_players%'\n"
                + "      - '&#ff0000Red'\n");

        this.ess.reload();

        final List<ArmorStand> stands = topDown(stands());
        assertEquals(2, stands.size(), "the placeholder hologram did not render");
        assertEquals("Online: " + this.server.getOnlinePlayers().size() + " of " + this.server.getMaxPlayers(),
                stands.get(0).getCustomName(), "the built-in placeholders were not replaced on the line");
        assertFalse(stands.get(1).getCustomName().contains("&"),
                "the line still carries raw '&' codes instead of being translated: " + stands.get(1).getCustomName());
        assertEquals(FormatUtil.replaceFormat("&#ff0000Red"), stands.get(1).getCustomName(),
                "the hex colour code was not translated on the line");
    }

    @Test
    public void aHologramWithAPermissionIsHiddenFromPlayersWithoutIt() {
        final PlayerMock allowed = this.server.addPlayer("holo_allowed");
        final PlayerMock denied = this.server.addPlayer("holo_denied");
        this.attachments.add(allowed.addAttachment(this.ess, "essence.holograms.vip", true));

        writeHolograms("holograms:\n"
                + "  vip:\n"
                + "    world: hologramworld\n"
                + "    x: 0.5\n"
                + "    y: 70.0\n"
                + "    z: 0.5\n"
                + "    permission: essence.holograms.vip\n"
                + "    lines:\n"
                + "      - 'Vip only'\n");

        this.ess.reload();

        final List<ArmorStand> stands = stands();
        assertEquals(1, stands.size(), "the permission-gated hologram was not spawned at all");
        final ArmorStand stand = stands.get(0);
        assertTrue(allowed.canSee(stand),
                "a player holding the hologram's permission cannot see it");
        assertFalse(denied.canSee(stand),
                "a player without the hologram's permission can see it");
    }

    @Test
    public void theHologramsModuleToggleGatesSpawning() {
        writeHolograms("holograms:\n"
                + "  gated:\n"
                + "    world: hologramworld\n"
                + "    x: 0.5\n"
                + "    y: 70.0\n"
                + "    z: 0.5\n"
                + "    lines:\n"
                + "      - 'Gated'\n");
        writeModuleEnabled("holograms", false);
        this.ess.reload();
        assertEquals(0, stands().size(),
                "an armor stand was spawned while the holograms module was switched off");

        writeModuleEnabled("holograms", true);
        this.ess.reload();
        assertEquals(1, stands().size(),
                "turning the holograms module back on did not spawn the hologram");
    }

    @Test
    public void aConfigFileReloadAppliesHologramSpacingAndTheModuleSwitch() {
        writeHolograms("holograms:\n"
                + "  welcome:\n"
                + "    world: hologramworld\n"
                + "    x: 0.5\n"
                + "    y: 64.0\n"
                + "    z: 0.5\n"
                + "    lines:\n"
                + "      - '&6Welcome'\n"
                + "      - '&7Second line'\n");
        this.ess.reload();
        assertEquals(2, stands().size(), "the fixture hologram did not render two lines");

        writeConfigValue("holograms.line-spacing", 0.5D);
        reloadConfigFile();
        final List<ArmorStand> spaced = topDown(stands());
        assertEquals(2, spaced.size(), "the hologram lost a line on a config.yml reload");
        assertEquals(0.5D, spaced.get(0).getLocation().getY() - spaced.get(1).getLocation().getY(), 0.001D,
                "a config.yml reload did not apply the new holograms.line-spacing");

        writeModuleEnabled("holograms", false);
        reloadConfigFile();
        assertEquals(0, stands().size(),
                "a config.yml reload did not remove the stands of a disabled holograms module");

        writeModuleEnabled("holograms", true);
        reloadConfigFile();
        assertEquals(2, stands().size(),
                "a config.yml reload did not respawn the holograms when the module was switched on");
    }

    private void reloadConfigFile() {
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(1L);
    }

    private void writeConfigValue(final String path, final Object value) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + path + " into config.yml", ex);
        }
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private List<ArmorStand> stands() {
        final List<ArmorStand> found = new ArrayList<>();
        for (final Entity entity : this.world.getEntities()) {
            if (entity instanceof ArmorStand) {
                found.add((ArmorStand) entity);
            }
        }
        return found;
    }

    private static List<ArmorStand> topDown(final List<ArmorStand> stands) {
        final List<ArmorStand> ordered = new ArrayList<>(stands);
        ordered.sort(new Comparator<ArmorStand>() {
            @Override
            public int compare(final ArmorStand first, final ArmorStand second) {
                return Double.compare(second.getLocation().getY(), first.getLocation().getY());
            }
        });
        return ordered;
    }

    private File hologramsFile() {
        return new File(this.ess.getDataFolder(), "holograms.yml");
    }

    private void writeHolograms(final String yaml) {
        try {
            Files.write(hologramsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write holograms.yml for the case", ex);
        }
    }

    private String readHologramFile() {
        try {
            return new String(Files.readAllBytes(hologramsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("holograms.yml was never written", ex);
        }
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private void writeModuleEnabled(final String id, final boolean enabled) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", enabled);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }
}
