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
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Zombie;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the DonutSMP-style spawner core on the custom spawners: a cycle spawns the configured count inside the
 * configured radius, stops at the max alive cap, respects a per-world and a per-region switch, leaves nothing
 * spawning while the block is broken, keeps a contained mob near its block, and a placed spawner item registers its
 * type and owner while mining it drops the same item back with both intact.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnerCoreTest {

    private static final NamespacedKey OWNER_KEY = new NamespacedKey("essence", "spawner-owner");
    private static final NamespacedKey TYPE_KEY = new NamespacedKey("essence", "spawner-type");

    private ServerMock server;
    private Essence ess;
    private World world;
    private SpawnerBlockListener listener;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("stackworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.listener = new SpawnerBlockListener(this.ess);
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
        for (final Entity entity : new ArrayList<>(this.world.getEntities())) {
            if (!(entity instanceof PlayerMock)) {
                entity.remove();
            }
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
    public void aCycleSpawnsTheConfiguredCount() {
        writeConfig("mobstack.radius", 0.0D);
        writeConfig("mobstack.spawner.spawn-count", 3);
        this.ess.reload();
        final Location block = this.spawnerAt(60, 64, 60);

        this.ess.getSpawnerRunner().run(1000L);

        assertEquals(3, this.zombiesNear(block, 3.0D),
                "one cycle did not spawn the configured count of three: " + this.zombiesNear(block, 3.0D));
    }

    @Test
    public void theMaxAliveCapStopsFurtherSpawns() {
        writeConfig("mobstack.radius", 0.0D);
        writeConfig("mobstack.spawner.spawn-count", 3);
        writeConfig("mobstack.spawner.max-mobs", 2);
        this.ess.reload();
        final Location block = this.spawnerAt(120, 64, 120);

        this.ess.getSpawnerRunner().run(1000L);
        assertEquals(2, this.zombiesNear(block, 3.0D),
                "the spawner did not stop at the max alive cap of two: " + this.zombiesNear(block, 3.0D));

        this.ess.getSpawnerRunner().run(100000L);
        assertEquals(2, this.zombiesNear(block, 3.0D),
                "a capped spawner spawned again past its max alive cap: " + this.zombiesNear(block, 3.0D));
    }

    @Test
    public void spawnsLandInsideTheConfiguredRadius() {
        writeConfig("mobstack.spawner.radius", 2.0D);
        this.ess.reload();
        final Location block = this.spawnerAt(180, 64, 180);

        this.ess.getSpawnerRunner().run(1000L);

        final Collection<Zombie> spawned = this.world.getEntitiesByClass(Zombie.class);
        assertEquals(1, spawned.size(), "one cycle did not spawn exactly one mob at the default count: "
                + spawned.size());
        final Location center = block.clone().add(0.5D, 1.0D, 0.5D);
        final double distance = spawned.iterator().next().getLocation().distance(center);
        assertTrue(distance <= 2.01D, "a spawned mob landed outside the configured radius of two: " + distance);
    }

    @Test
    public void aWorldSwitchRefusesTheSpawner() {
        writeConfig("mobstack.spawner.worlds.stackworld", Boolean.FALSE);
        this.ess.reload();
        final Location block = this.spawnerAt(240, 64, 240);

        this.ess.getSpawnerRunner().run(1000L);

        assertEquals(0, this.zombiesNear(block, 3.0D),
                "a spawner in a world switched to false still spawned its mob");
    }

    @Test
    public void aRefusingRegionStopsTheSpawnerInsideIt() {
        writeConfig("mobstack.spawner.regions.lobby.world", "stackworld");
        writeConfig("mobstack.spawner.regions.lobby.min-x", 280);
        writeConfig("mobstack.spawner.regions.lobby.min-y", 0);
        writeConfig("mobstack.spawner.regions.lobby.min-z", 280);
        writeConfig("mobstack.spawner.regions.lobby.max-x", 320);
        writeConfig("mobstack.spawner.regions.lobby.max-y", 255);
        writeConfig("mobstack.spawner.regions.lobby.max-z", 320);
        writeConfig("mobstack.spawner.regions.lobby.allow", Boolean.FALSE);
        this.ess.reload();
        final Location inside = this.spawnerAt(300, 64, 300);
        final Location outside = this.spawnerAt(600, 64, 600);

        this.ess.getSpawnerRunner().run(1000L);

        assertEquals(0, this.zombiesNear(inside, 3.0D),
                "a spawner inside a refusing region still spawned its mob");
        assertEquals(1, this.zombiesNear(outside, 3.0D),
                "a spawner outside the refusing region did not spawn its mob");
    }

    @Test
    public void aContainedMobReturnsToItsRadius() {
        writeConfig("mobstack.spawner.contained", Boolean.TRUE);
        writeConfig("mobstack.spawner.radius", 2.0D);
        this.ess.reload();
        final Location block = this.spawnerAt(360, 64, 360);
        this.ess.getSpawnerRunner().run(1000L);
        final Zombie spawned = this.world.getEntitiesByClass(Zombie.class).iterator().next();
        final Location center = block.clone().add(0.5D, 1.0D, 0.5D);

        spawned.teleport(center.clone().add(20.0D, 0.0D, 0.0D));
        this.ess.getSpawnerRunner().run(100000L);

        assertTrue(spawned.getLocation().distance(center) <= 2.01D,
                "a contained mob was left outside the radius: " + spawned.getLocation().distance(center));
    }

    @Test
    public void nothingSpawnsWhileTheBlockIsBroken() {
        final Location block = this.spawnerAt(420, 64, 420);
        block.getBlock().setType(Material.AIR);

        this.ess.getSpawnerRunner().run(1000L);

        assertEquals(0, this.zombiesNear(block, 3.0D), "a spawner kept spawning after its block was broken");
    }

    @Test
    public void placingASpawnerItemRegistersItsTypeAndOwner() {
        final PlayerMock player = this.server.addPlayer("spawner_owner");
        player.addAttachment(this.ess, SpawnerAccess.PLACE, true);
        final Block block = this.world.getBlockAt(480, 64, 480);
        final Block against = this.world.getBlockAt(480, 63, 480);
        against.setType(Material.STONE);
        block.setType(Material.SPAWNER);
        this.world.loadChunk(480 >> 4, 480 >> 4);

        final BlockPlaceEvent place = new BlockPlaceEvent(block, against.getState(), against,
                this.spawnerItem(EntityType.SKELETON, player.getUniqueId().toString()), player, true,
                EquipmentSlot.HAND);
        this.place(place);
        assertFalse(place.isCancelled(),
                "the spawner item was refused by a gate the owner held the node for");

        final YamlConfiguration written = YamlConfiguration.loadConfiguration(storeFile());
        final String key = SpawnerEntry.keyOf(block.getLocation());
        assertEquals("SKELETON", written.getString("spawners." + key + ".type"),
                "the placed spawner did not register its mob type: " + written.saveToString());
        assertEquals(player.getUniqueId().toString(), written.getString("spawners." + key + ".owner"),
                "the placed spawner did not register its owner: " + written.saveToString());
    }

    @Test
    public void miningTheSpawnerBlockDropsItWithItsTypeAndOwner() {
        final PlayerMock player = this.server.addPlayer("spawner_miner");
        player.addAttachment(this.ess, SpawnerAccess.PLACE, true);
        player.addAttachment(this.ess, SpawnerAccess.BREAK, true);
        final Block block = this.world.getBlockAt(540, 64, 540);
        final Block against = this.world.getBlockAt(540, 63, 540);
        against.setType(Material.STONE);
        block.setType(Material.SPAWNER);
        this.world.loadChunk(540 >> 4, 540 >> 4);
        final String owner = player.getUniqueId().toString();

        this.place(new BlockPlaceEvent(block, against.getState(), against,
                this.spawnerItem(EntityType.SKELETON, owner), player, true, EquipmentSlot.HAND));
        this.mining(new BlockBreakEvent(block, player));

        assertNull(this.ess.getSpawners().at(block.getLocation()),
                "the mined spawner is still registered in spawners.yml");
        final Collection<Item> drops = this.world.getEntitiesByClass(Item.class);
        assertTrue(!drops.isEmpty(), "mining the spawner block dropped nothing");
        final ItemStack dropped = drops.iterator().next().getItemStack();
        assertEquals(Material.SPAWNER, dropped.getType(), "the mined spawner did not drop a spawner item");
        final ItemMeta meta = dropped.getItemMeta();
        assertEquals("SKELETON", meta.getPersistentDataContainer().get(TYPE_KEY, PersistentDataType.STRING),
                "the dropped spawner lost its mob type");
        assertNotNull(meta.getPersistentDataContainer().get(OWNER_KEY, PersistentDataType.STRING),
                "the dropped spawner lost its owner");
        assertEquals(owner, meta.getPersistentDataContainer().get(OWNER_KEY, PersistentDataType.STRING),
                "the dropped spawner carries the wrong owner");
    }

    private void place(final BlockPlaceEvent event) {
        Essence.TESTING = false;
        try {
            this.listener.onPlace(event);
        } finally {
            Essence.TESTING = true;
        }
    }

    private void mining(final BlockBreakEvent event) {
        Essence.TESTING = false;
        try {
            this.listener.onBreak(event);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aConfigFileReloadRestartsTheSpawnerTaskWhenTheModuleIsSwitchedOn() {
        final Location block = this.spawnerAt(900, 64, 900);
        this.writeConfig("modules.mobstack.enabled", false);
        this.ess.reload();

        this.writeConfig("modules.mobstack.enabled", true);
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(1L);
        this.server.getScheduler().performTicks(20L);

        assertEquals(1, this.zombiesNear(block, 3.0D),
                "a config.yml reload did not restart the spawner task for an enabled mobstack module");
    }

    private ItemStack spawnerItem(final EntityType type, final String owner) {
        final ItemStack item = new ItemStack(Material.SPAWNER);
        final ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(TYPE_KEY, PersistentDataType.STRING, type.name());
        meta.getPersistentDataContainer().set(OWNER_KEY, PersistentDataType.STRING, owner);
        item.setItemMeta(meta);
        return item;
    }

    private Location spawnerAt(final int x, final int y, final int z) {
        final Location block = new Location(this.world, x, y, z);
        block.getBlock().setType(Material.SPAWNER);
        this.world.loadChunk(x >> 4, z >> 4);
        this.ess.getSpawners().set(block, EntityType.ZOMBIE, 100);
        return block;
    }

    private int zombiesNear(final Location block, final double radius) {
        final Location center = block.clone().add(0.5D, 1.0D, 0.5D);
        int count = 0;
        for (final Zombie zombie : this.world.getEntitiesByClass(Zombie.class)) {
            if (zombie.getLocation().distanceSquared(center) <= radius * radius) {
                count++;
            }
        }
        return count;
    }

    private File storeFile() {
        return new File(this.ess.getDataFolder(), "spawners.yml");
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(configFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(configFile().toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped config.yml", ex);
        }
    }

    private void writeConfig(final String path, final Object value) {
        final File file = configFile();
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + path + " into config.yml", ex);
        }
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }
}
