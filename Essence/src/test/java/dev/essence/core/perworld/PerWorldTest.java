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
package dev.essence.core.perworld;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.World;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the per-world spawn and game rule behaviour: a stored spawn is served and reported, a joining player lands on
 * it while the module is on and is left alone while it is off, the game rule command applies a whitelisted rule and
 * refuses an unknown rule or value, and a refused file write leaves no spawn and tells the sender.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PerWorldTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;
    private byte[] shippedSpawns;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("pwWorld");
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
            this.shippedSpawns = Files.readAllBytes(new File(this.ess.getDataFolder(), WorldSpawns.FILE_NAME).toPath());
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
    public void restoreFiles() throws IOException {
        final Path path = new File(this.ess.getDataFolder(), WorldSpawns.FILE_NAME).toPath();
        if (Files.isDirectory(path)) {
            Files.delete(path);
        }
        Files.write(path, this.shippedSpawns);
        Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        this.ess.reload();
    }

    @AfterEach
    public void cleanup() throws IOException {
        for (final PlayerMock player : this.server.getOnlinePlayers()) {
            player.disconnect();
        }
        this.restoreFiles();
    }

    @Test
    public void aSetSpawnIsStoredAndReported() throws Exception {
        final PlayerMock admin = this.granted("pw_admin_one", "essence.worldspawn");
        final World world = this.server.getWorld("pwWorld");
        assertNotNull(world, "the fixture world is missing");
        admin.teleport(new Location(world, 40.0D, 70.0D, 25.0D));

        this.dispatch(admin, "worldspawn set pwWorld");

        final Location stored = this.ess.getWorldSpawns().spawn("pwWorld");
        assertNotNull(stored, "/worldspawn set stored no spawn for the world");
        assertEquals(40, stored.getBlockX(), "the stored spawn is not where the sender stood (x)");
        assertEquals(25, stored.getBlockZ(), "the stored spawn is not where the sender stood (z)");
        admin.nextMessage();
        admin.nextMessage();
        this.dispatch(admin, "worldspawn info pwWorld");
        final String told = this.drain(admin);
        assertTrue(told.contains("40") && told.contains("25"),
                "the info line did not report the stored coordinates: " + told);
    }

    @Test
    public void aJoiningPlayerLandsOnTheStoredSpawn() throws Exception {
        final World world = this.server.getWorld("pwWorld");
        assertNotNull(world, "the fixture world is missing");
        this.ess.getWorldSpawns().setSpawn("pwWorld", new Location(world, 100.0D, 64.0D, 100.0D));

        final PlayerMock joiner = this.server.addPlayer("pw_joiner");
        joiner.teleport(world.getSpawnLocation());

        final PlayerMock arrival = this.server.addPlayer("pw_arrival");
        assertEquals(100, arrival.getLocation().getBlockX(),
                "a joining player was not sent to the stored spawn (x)");
        assertEquals(100, arrival.getLocation().getBlockZ(),
                "a joining player was not sent to the stored spawn (z)");
        joiner.disconnect();
        arrival.disconnect();
    }

    @Test
    public void theModuleSwitchLeavesAJoiningPlayerWhereTheyLand() throws Exception {
        final World world = this.server.getWorld("pwWorld");
        assertNotNull(world, "the fixture world is missing");
        this.ess.getWorldSpawns().setSpawn("pwWorld", new Location(world, 100.0D, 64.0D, 100.0D));
        this.setModule(false);

        final PlayerMock arrival = this.server.addPlayer("pw_arrival_off");
        arrival.teleport(new Location(world, 5.0D, 65.0D, 5.0D));
        final Location landed = arrival.getLocation();

        assertFalse(landed.getBlockX() == 100 && landed.getBlockZ() == 100,
                "modules.perworld.enabled is false, but the listener still moved the joining player");
        arrival.disconnect();
    }

    @Test
    public void theGameRuleCommandAppliesAWhitelistedRuleAndRefusesOthers() throws Exception {
        final PlayerMock admin = this.granted("pw_admin_rule", "essence.gamerule");
        final World world = this.server.getWorld("pwWorld");
        assertNotNull(world, "the fixture world is missing");

        this.dispatch(admin, "gamerule pwWorld keepInventory true");
        assertEquals(Boolean.TRUE, world.getGameRuleValue(GameRule.KEEP_INVENTORY),
                "a whitelisted game rule was not applied to the world");
        this.drain(admin);

        this.dispatch(admin, "gamerule pwWorld notARule true");
        final String unknown = this.drain(admin);
        assertTrue(unknown.contains("notARule"),
                "an unknown rule did not name the rule it refused: " + unknown);

        this.dispatch(admin, "gamerule pwWorld keepInventory maybe");
        final String invalid = this.drain(admin);
        assertTrue(invalid.contains("maybe"),
                "a non-boolean value did not name the value it refused: " + invalid);
    }

    @Test
    public void aRefusedWriteLeavesNoSpawnAndTellsTheSender() throws Exception {
        final PlayerMock admin = this.granted("pw_admin_refused", "essence.worldspawn");
        final Path path = new File(this.ess.getDataFolder(), WorldSpawns.FILE_NAME).toPath();
        Files.delete(path);
        Files.createDirectory(path);

        this.dispatch(admin, "worldspawn set pwWorld");

        final String told = this.drain(admin);
        assertTrue(told.contains("could not be saved"),
                "the sender was not told the spawn could not be saved: " + told);
        assertNull(this.ess.getWorldSpawns().spawn("pwWorld"),
                "a refused write still served a spawn");
    }

    private PlayerMock granted(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        while (player.nextMessage() != null) {
            // discard the join chatter
        }
        return player;
    }

    private void setModule(final boolean enabled) throws IOException {
        final Path path = new File(this.ess.getDataFolder(), "config.yml").toPath();
        final org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(path.toFile());
        config.set("modules.perworld.enabled", enabled);
        config.save(path.toFile());
        this.ess.reload();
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
}
