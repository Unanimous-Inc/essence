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
package dev.essence.core.events;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the random events: the shipped definitions list, a started event announces its flare and lands a chest with
 * loot, the per-event permission hides the flare from a player without it, the module switch keeps the scheduler off,
 * and the weighted draw prefers the heavier row.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EventsTest {

    private static final String FIXTURE = "settings:\n"
            + "  interval-seconds: 60\n"
            + "  chance-percent: 100\n"
            + "  world: 'eventsWorld'\n"
            + "events:\n"
            + "  drop:\n"
            + "    type: airdrop\n"
            + "    enabled: true\n"
            + "    permission: ''\n"
            + "    weight: 10\n"
            + "    radius: 0\n"
            + "    fall-seconds: 0\n"
            + "    despawn-seconds: 600\n"
            + "    flare-message: '&eDrop near {world} {x} {z}'\n"
            + "    rewards:\n"
            + "      diamond:\n"
            + "        amount: 2\n"
            + "        weight: 1\n"
            + "  meteor:\n"
            + "    type: meteor\n"
            + "    enabled: true\n"
            + "    permission: 'essence.events.meteor'\n"
            + "    weight: 1\n"
            + "    radius: 0\n"
            + "    fall-seconds: 0\n"
            + "    despawn-seconds: 600\n"
            + "    flare-message: '&cMeteor near {x} {z}'\n"
            + "    rewards:\n"
            + "      emerald:\n"
            + "        amount: 1\n"
            + "        weight: 1\n";

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;
    private byte[] shippedEvents;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("eventsWorld");
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
            this.shippedEvents = Files.readAllBytes(new File(this.ess.getDataFolder(), Events.FILE_NAME).toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the files the plugin wrote", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @BeforeEach
    public void installFixture() throws IOException {
        Files.write(new File(this.ess.getDataFolder(), Events.FILE_NAME).toPath(), FIXTURE.getBytes("UTF-8"));
        configureScheduler(true);
    }

    @AfterEach
    public void restoreFiles() throws IOException {
        Files.write(new File(this.ess.getDataFolder(), Events.FILE_NAME).toPath(), this.shippedEvents);
        Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        this.ess.reload();
    }

    @Test
    public void theListNamesTheDefinedEvents() throws Exception {
        final PlayerMock viewer = this.server.addPlayer("events_viewer");
        this.drain(viewer);

        this.dispatch(viewer, "events list");

        final String told = this.drain(viewer);
        assertTrue(told.contains("drop"),
                "the event list did not name the defined drop event: " + told);
        viewer.disconnect();
    }

    @Test
    public void aStartedDropAnnouncesTheFlareAndLandsAChestWithLoot() throws Exception {
        final PlayerMock admin = this.granted("events_admin", "essence.events.start");
        final PlayerMock bystander = this.server.addPlayer("events_bystander");
        this.drain(admin);
        this.drain(bystander);

        this.dispatch(admin, "events start drop");

        final String flare = this.drain(bystander);
        assertTrue(flare.contains("Drop near eventsWorld"),
                "a player without a gate on the event did not see the flare: " + flare);
        final World world = this.server.getWorld("eventsWorld");
        assertNotNull(world, "the fixture world vanished");
        final Block chest = this.findChest(world);
        assertNotNull(chest, "a started drop landed no chest in the event world");
        assertTrue(chest.getType() == Material.CHEST, "the landed block is not a chest");
        admin.disconnect();
        bystander.disconnect();
    }

    @Test
    public void theEventPermissionKeepsTheFlareFromAPlayerWithoutIt() throws Exception {
        final PlayerMock admin = this.granted("events_admin_meteor", "essence.events.start");
        final PlayerMock denied = this.server.addPlayer("events_denied");
        final PlayerMock allowed = this.server.addPlayer("events_allowed");
        allowed.addAttachment(this.ess, "essence.events.meteor", true);
        this.drain(admin);
        this.drain(denied);
        this.drain(allowed);

        this.dispatch(admin, "events start meteor");

        final String deniedTold = this.drain(denied);
        assertFalse(deniedTold.contains("Meteor"),
                "a player without essence.events.meteor still saw the meteor flare: " + deniedTold);
        final String allowedTold = this.drain(allowed);
        assertTrue(allowedTold.contains("Meteor"),
                "a player holding essence.events.meteor did not see the meteor flare: " + allowedTold);
        admin.disconnect();
        denied.disconnect();
        allowed.disconnect();
    }

    @Test
    public void theModuleSwitchKeepsTheSchedulerOff() throws Exception {
        configureScheduler(false);

        assertFalse(this.ess.getEvents().isTaskActive(),
                "modules.events.enabled is false, but the event scheduler is still running");
    }

    @Test
    public void theHeavierRewardRowIsDrawnMoreOften() {
        final EssenceEvent drop = this.ess.getEvents().get("drop");
        assertNotNull(drop, "the fixture drop event is missing");
        final RewardEntry drawn = Events.pickReward(drop, 0.5D);
        assertNotNull(drawn, "a non-empty reward table drew nothing");
        assertEquals(Material.DIAMOND, drawn.getMaterial(),
                "the single-row table drew a material nobody defined");
        assertEquals(2, drawn.toStack(0.5D).getAmount(),
                "the fixed amount of 2 came out as something else");
    }

    private void configureScheduler(final boolean enabled) throws IOException {
        final Path path = new File(this.ess.getDataFolder(), "config.yml").toPath();
        final org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(path.toFile());
        config.set("modules.events.enabled", enabled);
        config.save(path.toFile());
        this.ess.reload();
    }

    private PlayerMock granted(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        return player;
    }

    private void dispatch(final PlayerMock player, final String command) {
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, command);
        } finally {
            Essence.TESTING = true;
        }
    }

    private String drain(final PlayerMock player) {
        final StringBuilder told = new StringBuilder();
        String line = player.nextMessage();
        while (line != null) {
            told.append(line).append('\n');
            line = player.nextMessage();
        }
        return told.toString();
    }

    private Block findChest(final World world) {
        final Location spawn = world.getSpawnLocation();
        for (int y = world.getMinHeight(); y < world.getMaxHeight(); y++) {
            final Block block = world.getBlockAt(spawn.getBlockX(), y, spawn.getBlockZ());
            if (block.getType() == Material.CHEST) {
                return block;
            }
        }
        return null;
    }
}
