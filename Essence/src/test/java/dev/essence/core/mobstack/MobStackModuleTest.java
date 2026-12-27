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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDeathEvent;
import org.mockito.Mockito;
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
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins mob stacking and the custom spawners: nearby same-type mobs merge under a counted name up to the configured
 * cap, a mob outside the radius or with a name of its own is left alone, one death leaves the rest of a stack
 * standing, a custom spawner is written to {@code spawners.yml} before it is served, a refused write is answered as
 * a refusal, the runner spawns on the interval and the module switch stops both, and the admin node guards the
 * command.
 *
 * <p>One plugin load for the class; each case clears {@code spawners.yml}, the spawned mobs and restores the shipped
 * config.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MobStackModuleTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("stackworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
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
        for (final Entity entity : new ArrayList<>(this.world.getEntities())) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
        final File file = storeFile();
        if (file.isDirectory()) {
            file.delete();
        }
        try {
            Files.deleteIfExists(storeFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear spawners.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void twoNearbyZombiesShareOneStackCountOnTheName() {
        final Location at = new Location(this.world, 100, 70, 100);
        this.world.spawnEntity(at, EntityType.ZOMBIE);
        this.world.spawnEntity(at.clone().add(1, 0, 0), EntityType.ZOMBIE);

        final Collection<Zombie> zombies = this.world.getEntitiesByClass(Zombie.class);
        assertEquals(1, zombies.size(), "both zombies still stand on their own: " + zombies.size());
        final Zombie only = zombies.iterator().next();
        assertNotNull(only.getCustomName(), "the stack shows no count on its name");
        assertTrue(only.getCustomName().contains("x2"),
                "the name does not carry the count of two: " + only.getCustomName());
    }

    @Test
    public void aStackStopsAtTheConfiguredCap() {
        writeConfig("mobstack.max-stack", 2);
        this.ess.reload();
        final Location at = new Location(this.world, 140, 70, 140);
        this.world.spawnEntity(at, EntityType.ZOMBIE);
        this.world.spawnEntity(at.clone().add(1, 0, 0), EntityType.ZOMBIE);
        this.world.spawnEntity(at.clone().add(2, 0, 0), EntityType.ZOMBIE);

        final Collection<Zombie> zombies = this.world.getEntitiesByClass(Zombie.class);
        assertEquals(2, zombies.size(), "the stack grew past the configured cap of two: " + zombies.size());
        assertTrue(zombies.stream().anyMatch(zombie -> zombie.getCustomName() != null
                        && zombie.getCustomName().contains("x2")),
                "no stack of two was formed at the cap");
        assertEquals(1, zombies.stream().filter(zombie -> zombie.getCustomName() == null).count(),
                "the mob past the cap did not stay on its own");
    }

    @Test
    public void aMobOutsideTheRadiusDoesNotJoinTheStack() {
        writeConfig("mobstack.radius", 3.0D);
        this.ess.reload();
        final Location at = new Location(this.world, 200, 70, 200);
        this.world.spawnEntity(at, EntityType.ZOMBIE);
        this.world.spawnEntity(at.clone().add(20, 0, 0), EntityType.ZOMBIE);

        final Collection<Zombie> zombies = this.world.getEntitiesByClass(Zombie.class);
        assertEquals(2, zombies.size(), "a mob outside the radius was folded into the stack: " + zombies.size());
        assertTrue(zombies.stream().allMatch(zombie -> zombie.getCustomName() == null),
                "an unstacked mob was given a stack name");
    }

    @Test
    public void aNamedMobIsLeftAlone() {
        final Location at = new Location(this.world, 240, 70, 240);
        final Entity named = this.world.spawnEntity(at, EntityType.ZOMBIE);
        named.setCustomName("Bob");
        this.world.spawnEntity(at.clone().add(1, 0, 0), EntityType.ZOMBIE);

        final Collection<Zombie> zombies = this.world.getEntitiesByClass(Zombie.class);
        assertEquals(2, zombies.size(), "a mob with a name of its own was folded into a stack: " + zombies.size());
        assertTrue(zombies.stream().anyMatch(zombie -> "Bob".equals(zombie.getCustomName())),
                "the named mob lost its name");
    }

    @Test
    public void aKilledStackLeavesTheRestStanding() {
        final Location at = new Location(this.world, 280, 70, 280);
        this.world.spawnEntity(at, EntityType.ZOMBIE);
        this.world.spawnEntity(at.clone().add(1, 0, 0), EntityType.ZOMBIE);
        this.world.spawnEntity(at.clone().add(0, 0, 1), EntityType.ZOMBIE);
        final Collection<Zombie> stacked = this.world.getEntitiesByClass(Zombie.class);
        assertEquals(1, stacked.size(), "the three zombies did not stack into one");

        final EntityDeathEvent death = Mockito.mock(EntityDeathEvent.class);
        Mockito.when(death.getEntity()).thenReturn(stacked.iterator().next());
        this.ess.getMobStacker().onDeath(death);

        final Collection<Zombie> after = this.world.getEntitiesByClass(Zombie.class);
        assertTrue(after.stream().anyMatch(zombie -> zombie.getCustomName() != null
                        && zombie.getCustomName().contains("x2")),
                "killing one mob of a stack of three left nothing carrying the other two");
    }

    @Test
    public void aCustomSpawnerIsWrittenToTheStore() {
        final Location block = new Location(this.world, 300, 64, 300);
        final SpawnerEntry entry = this.ess.getSpawners().set(block, EntityType.ZOMBIE, 120);
        assertEquals(120, entry.getInterval(), "the interval registered is not the one asked for");

        final YamlConfiguration written = YamlConfiguration.loadConfiguration(storeFile());
        assertTrue(written.contains("spawners." + SpawnerEntry.keyOf(block) + ".type"),
                "the spawner never reached spawners.yml: " + written.saveToString());
        final SpawnerEntry read = this.ess.getSpawners().at(block);
        assertNotNull(read, "the store does not serve the spawner the file holds");
        assertEquals(EntityType.ZOMBIE, read.getType(), "the store serves the wrong mob type");
    }

    @Test
    public void aRefusedWriteLeavesNoSpawner() {
        final File file = storeFile();
        if (file.exists()) {
            assertTrue(file.delete(), "the fixture could not clear spawners.yml");
        }
        assertTrue(file.mkdir(), "the fixture could not stand a directory where spawners.yml goes");
        final Location block = new Location(this.world, 320, 64, 320);
        try {
            final IllegalStateException refused = assertThrows(IllegalStateException.class,
                    () -> this.ess.getSpawners().set(block, EntityType.ZOMBIE, 120),
                    "the store served a spawner the file refused to keep");
            assertTrue(refused.getMessage() != null && refused.getMessage().contains("spawners.yml"),
                    "the refusal does not name the file it could not write: " + refused.getMessage());
            assertEquals(null, this.ess.getSpawners().at(block),
                    "a refused write still left the spawner in what the store serves");
        } finally {
            file.delete();
        }
    }

    @Test
    public void theRunnerSpawnsTheConfiguredMobOnItsInterval() {
        writeConfig("mobstack.radius", 0.0D);
        this.ess.reload();
        final Location block = new Location(this.world, 400, 64, 400);
        block.getBlock().setType(Material.SPAWNER);
        this.world.loadChunk(block.getBlockX() >> 4, block.getBlockZ() >> 4);
        this.ess.getSpawners().set(block, EntityType.ZOMBIE, 100);

        this.ess.getSpawnerRunner().run(1000L);
        assertEquals(1, zombiesNear(block), "the first due tick spawned nothing");
        this.ess.getSpawnerRunner().run(2000L);
        assertEquals(1, zombiesNear(block), "the runner spawned again before its 100 ticks elapsed");
        this.ess.getSpawnerRunner().run(100000L);
        assertEquals(2, zombiesNear(block), "the runner did not spawn when the interval came round");
    }

    @Test
    public void theModuleSwitchStopsStackingAndSpawning() {
        final Location block = new Location(this.world, 500, 64, 500);
        block.getBlock().setType(Material.SPAWNER);
        this.world.loadChunk(block.getBlockX() >> 4, block.getBlockZ() >> 4);
        this.ess.getSpawners().set(block, EntityType.ZOMBIE, 20);
        writeConfig("modules.mobstack.enabled", false);
        this.ess.reload();

        final Location at = new Location(this.world, 520, 70, 520);
        this.world.spawnEntity(at, EntityType.ZOMBIE);
        this.world.spawnEntity(at.clone().add(1, 0, 0), EntityType.ZOMBIE);
        this.ess.getSpawnerRunner().run(100000L);

        assertEquals(2, this.world.getEntitiesByClass(Zombie.class).size(),
                "the module being off still merged two mobs or spawned from the custom spawner");
    }

    @Test
    public void theSpawnerAdminNodeGuardsTheCustomSpawnerCommands() throws Exception {
        final PlayerMock player = addPlayer("stack_player_three", "essence.spawner");
        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(player, "spawner set zombie");
            assertTrue(out.contains("essence.spawner.admin"),
                    "the refusal does not name the node the command needs: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theCommandRefusesWhenTheModuleIsOff() throws Exception {
        final PlayerMock admin = addPlayer("stack_player_four", "essence.spawner", "essence.spawner.admin");
        writeConfig("modules.mobstack.enabled", false);
        this.ess.reload();
        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(admin, "spawner info");
            assertTrue(out.contains("mobstack module is off"),
                    "the command did not say the module is off: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    private int zombiesNear(final Location block) {
        int count = 0;
        for (final Zombie zombie : this.world.getEntitiesByClass(Zombie.class)) {
            if (zombie.getLocation().distanceSquared(block.clone().add(0.5D, 1.0D, 0.5D)) <= 9.0D) {
                count++;
            }
        }
        return count;
    }

    private PlayerMock addPlayer(final String name, final String... nodes) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
        return player;
    }

    private String dispatchForOutput(final PlayerMock player, final String command) {
        drain(player);
        this.server.dispatchCommand(player, command);
        return drain(player);
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    private File storeFile() {
        return new File(this.ess.getDataFolder(), "spawners.yml");
    }

    private void writeConfig(final String path, final Object value) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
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
}
