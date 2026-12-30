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
package dev.essence.core.npcs;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEntityEvent;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the NPC module: an NPC read from {@code npcs.yml} spawns one living entity carrying its coloured name; the
 * command creates, renames, gives a click command and deletes one; right-clicking an NPC runs its command as the
 * clicking player; a player without the NPC's permission does not see it; and the {@code modules.npcs.enabled}
 * switch keeps every NPC out of the world while it is off.
 *
 * <p>One plugin load for the class, because a plugin startup is the binding constraint of the suite; each case writes
 * the files it needs and the fixture restores the shipped config and an empty npcs file afterwards.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class NpcModuleTest {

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
        this.world = this.server.addSimpleWorld("npcworld");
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
            Files.deleteIfExists(npcsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear npcs.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void anNpcInTheFileIsSpawnedOnReload() {
        writeNpcs("npcs:\n"
                + "  guide:\n"
                + "    world: npcworld\n"
                + "    x: 0.5\n"
                + "    y: 64.0\n"
                + "    z: 0.5\n"
                + "    name: '&6Guide'\n"
                + "    type: VILLAGER\n");

        this.ess.reload();

        final List<LivingEntity> entities = npcs();
        assertEquals(1, entities.size(),
                "an npc in npcs.yml spawned " + entities.size() + " entities after reload");
        assertEquals(FormatUtil.replaceFormat("&6Guide"), entities.get(0).getCustomName(),
                "the npc's name was not taken from npcs.yml with its colour code translated");
    }

    @Test
    public void theCommandCreatesRenamesCommandsAndDeletesAnNpc() {
        final PlayerMock builder = this.server.addPlayer("npc_builder");
        builder.teleport(new Location(this.world, 2.5D, 64.0D, 2.5D));
        this.attachments.add(builder.addAttachment(this.ess, "essence.npc", true));
        this.attachments.add(builder.addAttachment(this.ess, "essence.npc.admin", true));
        Essence.TESTING = false;
        try {
            dispatch(builder, "npc create guide Hello there");
            assertEquals(1, npcs().size(), "/npc create did not spawn the npc");
            assertEquals("Hello there", npcs().get(0).getCustomName(), "the created npc name reads the wrong text");
            assertTrue(readNpcFile().contains("guide"), "the created npc was not written to npcs.yml");

            dispatch(builder, "npc rename guide Shop keeper");
            assertEquals("Shop keeper", npcs().get(0).getCustomName(), "/npc rename did not re-render the name");

            dispatch(builder, "npc command guide broadcast Hello from npc");
            assertTrue(readNpcFile().contains("broadcast Hello from npc"),
                    "/npc command did not store the command in npcs.yml");

            dispatch(builder, "npc delete guide");
            assertEquals(0, npcs().size(), "/npc delete left the npc in the world");
            assertFalse(readNpcFile().contains("guide"), "the deleted npc is still in npcs.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void rightClickingAnNpcRunsItsCommand() {
        writeNpcs("npcs:\n"
                + "  greeter:\n"
                + "    world: npcworld\n"
                + "    x: 1.0\n"
                + "    y: 64.0\n"
                + "    z: 1.0\n"
                + "    name: 'Greeter'\n"
                + "    type: VILLAGER\n"
                + "    command: broadcast Hello from %player%\n");
        final PlayerMock visitor = this.server.addPlayer("npc_visitor");
        this.attachments.add(visitor.addAttachment(this.ess, "essence.broadcast", true));

        this.ess.reload();
        final LivingEntity npc = npcs().get(0);
        Essence.TESTING = false;
        try {
            final PlayerInteractEntityEvent event = new PlayerInteractEntityEvent(visitor, npc);
            this.server.getPluginManager().callEvent(event);
            assertTrue(event.isCancelled(), "right-clicking an npc did not cancel the vanilla interaction");
            assertTrue(said(visitor, "Hello from npc_visitor"),
                    "right-clicking the npc did not run its command with %player% expanded to the clicker");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anNpcWithAPermissionIsHiddenFromPlayersWithoutIt() {
        final PlayerMock allowed = this.server.addPlayer("npc_allowed");
        final PlayerMock denied = this.server.addPlayer("npc_denied");
        this.attachments.add(allowed.addAttachment(this.ess, "essence.npcs.vip", true));

        writeNpcs("npcs:\n"
                + "  vip:\n"
                + "    world: npcworld\n"
                + "    x: 0.5\n"
                + "    y: 70.0\n"
                + "    z: 0.5\n"
                + "    name: 'Vip only'\n"
                + "    type: VILLAGER\n"
                + "    permission: essence.npcs.vip\n");

        this.ess.reload();

        final List<LivingEntity> entities = npcs();
        assertEquals(1, entities.size(), "the permission-gated npc was not spawned at all");
        final LivingEntity npc = entities.get(0);
        assertTrue(allowed.canSee(npc), "a player holding the npc's permission cannot see it");
        assertFalse(denied.canSee(npc), "a player without the npc's permission can see it");
    }

    @Test
    public void theNpcsModuleToggleGatesSpawning() {
        writeNpcs("npcs:\n"
                + "  gated:\n"
                + "    world: npcworld\n"
                + "    x: 0.5\n"
                + "    y: 70.0\n"
                + "    z: 0.5\n"
                + "    name: 'Gated'\n"
                + "    type: VILLAGER\n");
        writeModuleEnabled("npcs", false);
        this.ess.reload();
        assertEquals(0, npcs().size(), "an npc was spawned while the npcs module was switched off");

        writeModuleEnabled("npcs", true);
        this.ess.reload();
        assertEquals(1, npcs().size(), "turning the npcs module back on did not spawn the npc");
    }

    @Test
    public void aConfigFileReloadAppliesTheModuleSwitch() {
        writeNpcs("npcs:\n"
                + "  gated:\n"
                + "    world: npcworld\n"
                + "    x: 0.5\n"
                + "    y: 70.0\n"
                + "    z: 0.5\n"
                + "    name: 'Gated'\n"
                + "    type: VILLAGER\n");
        this.ess.reload();
        assertEquals(1, npcs().size(), "the fixture npc did not spawn");

        writeModuleEnabled("npcs", false);
        reloadConfigFile();
        assertEquals(0, npcs().size(),
                "a config.yml reload did not remove the npc of a disabled npcs module");

        writeModuleEnabled("npcs", true);
        reloadConfigFile();
        assertEquals(1, npcs().size(),
                "a config.yml reload did not respawn the npc when the module was switched on");
    }

    private void reloadConfigFile() {
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(1L);
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private boolean said(final PlayerMock player, final String fragment) {
        String message = player.nextMessage();
        for (int count = 0; message != null && count < 20; count++) {
            if (message.contains(fragment)) {
                return true;
            }
            message = player.nextMessage();
        }
        return false;
    }

    private List<LivingEntity> npcs() {
        final List<LivingEntity> found = new ArrayList<>();
        for (final Entity entity : this.world.getEntities()) {
            if (entity instanceof LivingEntity && !(entity instanceof Player)
                    && !entity.getScoreboardTags().contains("essence_hologram")) {
                found.add((LivingEntity) entity);
            }
        }
        return found;
    }

    private File npcsFile() {
        return new File(this.ess.getDataFolder(), "npcs.yml");
    }

    private void writeNpcs(final String yaml) {
        try {
            Files.write(npcsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write npcs.yml for the case", ex);
        }
    }

    private String readNpcFile() {
        try {
            return new String(Files.readAllBytes(npcsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("npcs.yml was never written", ex);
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
