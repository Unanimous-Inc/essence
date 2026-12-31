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
import dev.essence.core.holograms.Hologram;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the stack half of the DonutSMP-style spawner: placing another spawner of the same type on the block raises the
 * stack up to the configured cap and refuses the rest, the cycle speeds up with the stack by the configured curve,
 * mining the block drops one spawner item per stack with its type and owner intact, the stack floats on a hologram
 * above the block that a config switch can turn off, and the module switch and the world switch still bind.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnerStackTest {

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
        for (final String name : new String[]{"spawners.yml", "holograms.yml"}) {
            try {
                Files.deleteIfExists(new File(this.ess.getDataFolder(), name).toPath());
            } catch (final IOException ex) {
                throw new AssertionError("could not clear " + name + " for the next case", ex);
            }
        }
        this.ess.getSpawners().reloadConfig();
        this.ess.getHolograms().reloadConfig();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void aSecondSpawnerOfTheSameTypeRaisesTheStack() {
        final Block block = this.spawnerBlock(60, 64, 60);
        final PlayerMock player = this.server.addPlayer("stack_placer");

        this.place(block, player, "owner-one");
        this.place(block, player, "owner-one");

        final int stack = this.storedStack(block);
        assertEquals(2, stack, "placing a second spawner of the same type did not raise the stack to two: "
                + this.storeText());
    }

    @Test
    public void theStackCapRefusesFurtherPlacements() {
        writeConfig("mobstack.spawner.stack-cap", 2);
        this.ess.reload();
        final Block block = this.spawnerBlock(120, 64, 120);
        final PlayerMock player = this.server.addPlayer("stack_cap");

        this.place(block, player, "owner-two");
        this.place(block, player, "owner-two");
        final BlockPlaceEvent third = this.place(block, player, "owner-two");

        assertTrue(third.isCancelled(), "a third placement past the stack cap of two was not refused");
        assertEquals(2, this.storedStack(block), "a placement past the cap still raised the stack: "
                + this.storeText());
    }

    @Test
    public void aStackedSpawnerCyclesFasterThanTheBaseInterval() {
        writeConfig("mobstack.radius", 0.0D);
        writeConfig("mobstack.spawner-interval", 100);
        writeConfig("mobstack.spawner.stack-speed-percent", 10);
        this.ess.reload();
        final Block block = this.spawnerBlock(180, 64, 180);
        final PlayerMock player = this.server.addPlayer("stack_rate");
        this.place(block, player, "owner-three");
        this.place(block, player, "owner-three");
        assertEquals(2, this.storedStack(block), "the fixture did not stack the spawner to two: "
                + this.storeText());

        this.ess.getSpawnerRunner().run(1000L);
        assertEquals(1, this.zombiesNear(block), "the stacked spawner did not spawn on the first due tick");
        this.ess.getSpawnerRunner().run(5500L);
        assertEquals(2, this.zombiesNear(block),
                "a stack of two did not speed its cycle by ten percent (ninety ticks instead of one hundred): "
                        + this.zombiesNear(block));
    }

    @Test
    public void miningAStackDropsOneSpawnerPerStack() {
        final Block block = this.spawnerBlock(240, 64, 240);
        final PlayerMock player = this.server.addPlayer("stack_miner");
        this.place(block, player, "owner-four");
        this.place(block, player, "owner-four");
        this.place(block, player, "owner-four");

        this.mining(block, player);

        final Collection<Item> drops = this.world.getEntitiesByClass(Item.class);
        assertEquals(3, drops.size(), "mining a stack of three dropped " + drops.size() + " spawner items");
        for (final Item drop : drops) {
            final ItemStack stack = drop.getItemStack();
            assertEquals(Material.SPAWNER, stack.getType(), "a dropped spawner item is not a spawner: " + stack);
            final ItemMeta meta = stack.getItemMeta();
            assertEquals("ZOMBIE", meta.getPersistentDataContainer().get(TYPE_KEY, PersistentDataType.STRING),
                    "a dropped spawner item lost its mob type");
            assertEquals("owner-four", meta.getPersistentDataContainer().get(OWNER_KEY, PersistentDataType.STRING),
                    "a dropped spawner item lost its owner");
        }
    }

    @Test
    public void theStackFloatsOnAHologramThatTheSwitchCanTurnOff() {
        final Block block = this.spawnerBlock(300, 64, 300);
        final PlayerMock player = this.server.addPlayer("stack_hologram");
        this.place(block, player, "owner-five");
        this.place(block, player, "owner-five");

        final Hologram shown = this.hologramAbove(block);
        assertNotNull(shown, "a stack of two left no hologram above the block: " + this.holograms());
        assertTrue(String.valueOf(shown.getLines()).contains("x2"),
                "the hologram above the stack does not carry the stack count: " + shown.getLines());

        writeConfig("mobstack.spawner.stack-hologram", Boolean.FALSE);
        this.ess.reload();
        for (final Hologram hologram : this.ess.getHolograms().all().values()) {
            this.ess.getHolograms().delete(hologram.getId());
        }
        final Block offBlock = this.spawnerBlock(360, 64, 360);
        this.place(offBlock, player, "owner-five");
        this.place(offBlock, player, "owner-five");
        assertEquals(null, this.hologramAbove(offBlock),
                "the stack-hologram switch being off still left a hologram above the block: " + this.holograms());
    }

    @Test
    public void theHologramsModuleSwitchOffLeavesTheStackWithoutAHologram() {
        writeConfig("modules.holograms.enabled", Boolean.FALSE);
        this.ess.reload();
        final Block block = this.spawnerBlock(540, 64, 540);
        final PlayerMock player = this.server.addPlayer("stack_holo_off");
        this.place(block, player, "owner-eight");
        this.place(block, player, "owner-eight");

        assertEquals(2, this.storedStack(block),
                "switching the holograms module off changed the stack count: " + this.storeText());
        assertNull(this.hologramAbove(block),
                "with the holograms module switched off, the stack still wrote a hologram: " + this.holograms());
        assertTrue(this.ess.getHolograms().all().isEmpty(),
                "with the holograms module switched off, a spawner hologram was still kept: " + this.holograms());
    }

    @Test
    public void theHologramsModuleSwitchOnCreatesTheStackHologram() {
        writeConfig("modules.holograms.enabled", Boolean.TRUE);
        this.ess.reload();
        final Block block = this.spawnerBlock(600, 64, 600);
        final PlayerMock player = this.server.addPlayer("stack_holo_on");
        this.place(block, player, "owner-nine");
        this.place(block, player, "owner-nine");

        final Hologram shown = this.hologramAbove(block);
        assertNotNull(shown,
                "with the holograms module switched on, the stack left no hologram: " + this.holograms());
        assertTrue(String.valueOf(shown.getLines()).contains("x2"),
                "the hologram above the stack does not carry the stack count: " + shown.getLines());
        assertEquals(2, this.storedStack(block),
                "the on case did not stack two spawners: " + this.storeText());
        assertEquals(1, this.world.getEntitiesByClass(ArmorStand.class).size(),
                "with the holograms module switched on, the stack hologram was stored but not rendered");
    }

    @Test
    public void switchingTheHologramsModuleOffRemovesAnExistingStackHologram() {
        final Block block = this.spawnerBlock(660, 64, 660);
        final PlayerMock player = this.server.addPlayer("stack_holo_clear");
        this.place(block, player, "owner-ten");
        this.place(block, player, "owner-ten");
        assertNotNull(this.hologramAbove(block),
                "the fixture did not float a hologram above the stacked block: " + this.holograms());

        writeConfig("modules.holograms.enabled", Boolean.FALSE);
        this.ess.reload();
        this.place(block, player, "owner-ten");

        assertNull(this.hologramAbove(block),
                "the stack kept its hologram after the holograms module was switched off: " + this.holograms());
        assertEquals(3, this.storedStack(block),
                "switching the holograms module off changed the stack count: " + this.storeText());
    }

    @Test
    public void reEnablingTheHologramsModuleRestoresAnEligibleStackHologram() {
        writeConfig("modules.holograms.enabled", Boolean.FALSE);
        this.ess.reload();
        final Block block = this.spawnerBlock(720, 64, 720);
        final PlayerMock player = this.server.addPlayer("stack_holo_reenable");
        this.place(block, player, "owner-eleven");
        this.place(block, player, "owner-eleven");
        assertNull(this.hologramAbove(block),
                "the fixture still had a hologram while the holograms module was off: " + this.holograms());

        writeConfig("modules.holograms.enabled", Boolean.TRUE);
        this.ess.reload();

        final Hologram shown = this.hologramAbove(block);
        assertNotNull(shown,
                "re-enabling the holograms module did not restore the stack hologram: " + this.holograms());
        assertTrue(String.valueOf(shown.getLines()).contains("x2"),
                "the restored hologram does not carry the stack count: " + shown.getLines());
        assertEquals(2, this.storedStack(block),
                "re-enabling the holograms module changed the stack count: " + this.storeText());
    }

    @Test
    public void aReloadRestoresAMissingStackHologramWhileTheHologramsModuleStaysOn() {
        final Block block = this.spawnerBlock(780, 64, 780);
        final PlayerMock player = this.server.addPlayer("stack_holo_reload");
        this.place(block, player, "owner-twelve");
        this.place(block, player, "owner-twelve");
        final Hologram shown = this.hologramAbove(block);
        assertNotNull(shown, "the fixture did not float a hologram above the stacked block: " + this.holograms());

        this.ess.getHolograms().delete(shown.getId());
        assertNull(this.hologramAbove(block),
                "the fixture did not remove the stack hologram before the reload: " + this.holograms());

        this.ess.reload();

        assertNotNull(this.hologramAbove(block),
                "a reload with the holograms module still on did not restore the stack hologram: "
                        + this.holograms());
    }

    @Test
    public void aSwitchedOffModuleLeavesTheStackAndTheDropsAlone() {
        final Block block = this.spawnerBlock(420, 64, 420);
        final PlayerMock player = this.server.addPlayer("stack_off");
        writeConfig("modules.mobstack.enabled", Boolean.FALSE);
        this.ess.reload();

        this.place(block, player, "owner-six");
        this.mining(block, player);

        assertTrue(this.world.getEntitiesByClass(Item.class).isEmpty(),
                "a switched-off mobstack module dropped a spawner item when the block was mined");
        assertEquals(0, this.storedStack(block),
                "a switched-off mobstack module registered a stack: " + this.storeText());
    }

    @Test
    public void theWorldSwitchStillRefusesAStackedSpawner() {
        writeConfig("mobstack.radius", 0.0D);
        writeConfig("mobstack.spawner.worlds.stackworld", Boolean.FALSE);
        this.ess.reload();
        final Block block = this.spawnerBlock(480, 64, 480);
        final PlayerMock player = this.server.addPlayer("stack_world");
        this.place(block, player, "owner-seven");
        this.place(block, player, "owner-seven");

        this.ess.getSpawnerRunner().run(1000L);

        assertEquals(0, this.zombiesNear(block),
                "a stacked spawner in a world switched to false still spawned its mob");
    }

    private BlockPlaceEvent place(final Block block, final PlayerMock player, final String owner) {
        final Block against = this.world.getBlockAt(block.getX(), block.getY() - 1, block.getZ());
        against.setType(Material.STONE);
        player.addAttachment(this.ess, SpawnerAccess.PLACE, true);
        player.addAttachment(this.ess, SpawnerAccess.UPGRADE, true);
        final BlockPlaceEvent event = new BlockPlaceEvent(block, against.getState(), against,
                this.spawnerItem(owner), player, true, EquipmentSlot.HAND);
        Essence.TESTING = false;
        try {
            this.listener.onPlace(event);
        } finally {
            Essence.TESTING = true;
        }
        return event;
    }

    private void mining(final Block block, final PlayerMock player) {
        player.addAttachment(this.ess, SpawnerAccess.BREAK, true);
        Essence.TESTING = false;
        try {
            this.listener.onBreak(new BlockBreakEvent(block, player));
        } finally {
            Essence.TESTING = true;
        }
    }

    private ItemStack spawnerItem(final String owner) {
        final ItemStack item = new ItemStack(Material.SPAWNER);
        final ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(TYPE_KEY, PersistentDataType.STRING, EntityType.ZOMBIE.name());
        meta.getPersistentDataContainer().set(OWNER_KEY, PersistentDataType.STRING, owner);
        item.setItemMeta(meta);
        return item;
    }

    private Block spawnerBlock(final int x, final int y, final int z) {
        final Block block = this.world.getBlockAt(x, y, z);
        block.setType(Material.SPAWNER);
        this.world.loadChunk(x >> 4, z >> 4);
        return block;
    }

    private int storedStack(final Block block) {
        final YamlConfiguration written = YamlConfiguration.loadConfiguration(storeFile());
        final String key = SpawnerEntry.keyOf(block.getLocation());
        return written.getInt("spawners." + key + ".stack", 0);
    }

    private String storeText() {
        return YamlConfiguration.loadConfiguration(storeFile()).saveToString();
    }

    private Hologram hologramAbove(final Block block) {
        for (final Hologram hologram : this.ess.getHolograms().all().values()) {
            if (!this.world.getName().equals(hologram.getWorld())) {
                continue;
            }
            if (Math.abs(hologram.getX() - (block.getX() + 0.5D)) <= 0.01D
                    && Math.abs(hologram.getZ() - (block.getZ() + 0.5D)) <= 0.01D
                    && hologram.getY() > block.getY() && hologram.getY() < block.getY() + 3.0D) {
                return hologram;
            }
        }
        return null;
    }

    private String holograms() {
        final StringBuilder builder = new StringBuilder();
        for (final Hologram hologram : this.ess.getHolograms().all().values()) {
            builder.append(hologram.getId()).append('@').append(hologram.getWorld()).append(':')
                    .append(hologram.getX()).append(',').append(hologram.getY()).append(',')
                    .append(hologram.getZ()).append(' ').append(hologram.getLines()).append('\n');
        }
        return builder.toString();
    }

    private int zombiesNear(final Block block) {
        final Location center = block.getLocation().add(0.5D, 1.0D, 0.5D);
        int count = 0;
        for (final Zombie zombie : this.world.getEntitiesByClass(Zombie.class)) {
            if (zombie.getLocation().distanceSquared(center) <= 9.0D) {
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
