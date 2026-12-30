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
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.permissions.PermissionAttachment;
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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins who may place, break and upgrade a spawner block, and the per-player cap on the spawner blocks one player
 * owns: a missing node refuses the action by name, the cap refuses a placement past it and quotes the cap, the
 * bypass lifts it, and breaking a spawner frees the slot it took.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnerPermissionsTest {

    private static final NamespacedKey OWNER_KEY = new NamespacedKey("essence", "spawner-owner");
    private static final NamespacedKey TYPE_KEY = new NamespacedKey("essence", "spawner-type");

    private ServerMock server;
    private Essence ess;
    private World world;
    private SpawnerBlockListener listener;
    private byte[] shippedConfig;
    private int serial;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("spawnerpermworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.listener = new SpawnerBlockListener(this.ess);
        try {
            this.shippedConfig = Files.readAllBytes(this.configFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void restoreTheShippedConfig() throws Exception {
        Files.write(this.configFile().toPath(), this.shippedConfig);
        this.ess.reload();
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
            Files.deleteIfExists(new File(this.ess.getDataFolder(), Spawners.FILE_NAME).toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear spawners.yml for the next case", ex);
        }
    }

    @Test
    public void placingWithoutThePlaceNodeIsRefusedByName() {
        final PlayerMock player = this.player("perm_place_denied");
        final Block block = this.freeBlock();
        final BlockPlaceEvent place = this.place(block, player);

        assertTrue(place.isCancelled(), "a player without essence.spawner.place placed a spawner block");
        assertNull(this.ess.getSpawners().at(block.getLocation()),
                "the refused placement registered a spawner in spawners.yml");
        final String told = this.drain(player);
        assertTrue(told.contains("essence.spawner.place"),
                "the placement refusal did not name essence.spawner.place: " + told);
    }

    @Test
    public void placingWithThePlaceNodeRegistersTheSpawner() {
        final PlayerMock player = this.player("perm_place_allowed", "essence.spawner.place");
        final Block block = this.freeBlock();
        final BlockPlaceEvent place = this.place(block, player);

        assertFalse(place.isCancelled(), "a player holding essence.spawner.place was refused a placement");
        assertNotNull(this.ess.getSpawners().at(block.getLocation()),
                "the permitted placement did not register a spawner");
    }

    @Test
    public void theAdminNodeCarriesThePlaceGate() {
        final PlayerMock player = this.player("perm_place_admin", "essence.spawner.admin");
        final Block block = this.freeBlock();
        final BlockPlaceEvent place = this.place(block, player);

        assertFalse(place.isCancelled(), "essence.spawner.admin did not carry the placement gate");
        assertNotNull(this.ess.getSpawners().at(block.getLocation()),
                "the admin bypass did not register the spawner");
    }

    @Test
    public void breakingWithoutTheBreakNodeIsRefusedByName() {
        final PlayerMock placer = this.player("perm_break_owner", "essence.spawner.place");
        final PlayerMock miner = this.player("perm_break_denied");
        final Block block = this.freeBlock();
        this.ess.getSpawners().set(block.getLocation(), EntityType.ZOMBIE, 100,
                placer.getUniqueId().toString());

        final BlockBreakEvent broke = this.mining(block, miner);

        assertTrue(broke.isCancelled(), "a player without essence.spawner.break mined a spawner block");
        assertNotNull(this.ess.getSpawners().at(block.getLocation()),
                "the refused break removed the spawner from spawners.yml");
        final String told = this.drain(miner);
        assertTrue(told.contains("essence.spawner.break"),
                "the break refusal did not name essence.spawner.break: " + told);
    }

    @Test
    public void breakingWithTheBreakNodeFreesTheSlot() {
        this.writeConfig("mobstack.spawner.limits.enabled", Boolean.TRUE);
        this.writeConfig("mobstack.spawner.limits.default", 1);
        this.ess.reload();
        final PlayerMock owner = this.player("perm_slot_owner", "essence.spawner.place",
                "essence.spawner.break");
        final Block first = this.freeBlock();
        this.listener.onPlace(this.place(first, owner));
        assertNotNull(this.ess.getSpawners().at(first.getLocation()),
                "the first spawner was not placed, so the freed-slot case proves nothing");

        final Block second = this.freeBlock();
        assertTrue(this.place(second, owner).isCancelled(),
                "a second spawner went through past a cap of one, so the freed-slot case proves nothing: "
                        + this.drain(owner));

        final BlockBreakEvent broke = this.mining(first, owner);
        assertFalse(broke.isCancelled(), "the owner holding essence.spawner.break could not mine their spawner");

        final BlockPlaceEvent place = this.place(second, owner);
        assertFalse(place.isCancelled(),
                "the slot the broken spawner freed was not given back: " + this.drain(owner));
        assertNotNull(this.ess.getSpawners().at(second.getLocation()),
                "the placement after the break did not register its spawner");
    }

    @Test
    public void aPlacementPastTheCapIsRefusedWithTheCapNumber() {
        this.writeConfig("mobstack.spawner.limits.enabled", Boolean.TRUE);
        this.writeConfig("mobstack.spawner.limits.default", 1);
        this.ess.reload();
        final PlayerMock owner = this.player("perm_cap", "essence.spawner.place");
        final Block first = this.freeBlock();
        this.listener.onPlace(this.place(first, owner));
        assertNotNull(this.ess.getSpawners().at(first.getLocation()),
                "the first spawner was not placed, so the cap case proves nothing");

        final Block second = this.freeBlock();
        final BlockPlaceEvent place = this.place(second, owner);

        assertTrue(place.isCancelled(), "a second spawner was placed past a cap of one");
        assertNull(this.ess.getSpawners().at(second.getLocation()),
                "the refused placement past the cap registered a spawner");
        final String told = this.drain(owner);
        assertTrue(told.contains("1"),
                "the cap refusal does not quote the cap of one: " + told);
    }

    @Test
    public void theBypassNodeLiftsTheCap() {
        this.writeConfig("mobstack.spawner.limits.enabled", Boolean.TRUE);
        this.writeConfig("mobstack.spawner.limits.default", 1);
        this.ess.reload();
        final PlayerMock owner = this.player("perm_cap_bypass", "essence.spawner.place",
                "essence.spawner.limit.bypass");
        this.listener.onPlace(this.place(this.freeBlock(), owner));

        final Block second = this.freeBlock();
        final BlockPlaceEvent place = this.place(second, owner);

        assertFalse(place.isCancelled(),
                "essence.spawner.limit.bypass did not lift the cap: " + this.drain(owner));
        assertNotNull(this.ess.getSpawners().at(second.getLocation()),
                "the bypassed placement did not register its spawner");
    }

    @Test
    public void aLimitNodeRaisesTheCapAboveTheDefault() {
        this.writeConfig("mobstack.spawner.limits.enabled", Boolean.TRUE);
        this.writeConfig("mobstack.spawner.limits.default", 1);
        this.ess.reload();
        final PlayerMock owner = this.player("perm_cap_rank", "essence.spawner.place",
                "essence.spawner.limit.2");
        this.listener.onPlace(this.place(this.freeBlock(), owner));

        final Block second = this.freeBlock();
        final BlockPlaceEvent place = this.place(second, owner);

        assertFalse(place.isCancelled(),
                "essence.spawner.limit.2 did not raise the cap above the default of one: " + this.drain(owner));
        assertNotNull(this.ess.getSpawners().at(second.getLocation()),
                "the raised-cap placement did not register its spawner");
    }

    @Test
    public void theCapIsOffUntilItIsSwitchedOn() {
        final PlayerMock owner = this.player("perm_cap_off", "essence.spawner.place");
        final Block first = this.freeBlock();
        this.listener.onPlace(this.place(first, owner));

        final Block second = this.freeBlock();
        final BlockPlaceEvent place = this.place(second, owner);

        assertFalse(place.isCancelled(),
                "a cap that is not switched on refused a placement: " + this.drain(owner));
        assertNotNull(this.ess.getSpawners().at(second.getLocation()),
                "the unlimited placement did not register its spawner");
    }

    @Test
    public void stackingOntoARegisteredSpawnerStillTakesThePlaceNode() {
        final PlayerMock owner = this.player("perm_stack_denied");
        final Block block = this.freeBlock();
        this.ess.getSpawners().set(block.getLocation(), EntityType.ZOMBIE, 100,
                owner.getUniqueId().toString());

        final BlockPlaceEvent place = this.place(block, owner);

        assertTrue(place.isCancelled(),
                "a player without essence.spawner.place stacked a spawner onto a registered block");
        final String told = this.drain(owner);
        assertTrue(told.contains("essence.spawner.place"),
                "the stacking refusal did not name essence.spawner.place: " + told);
    }

    @Test
    public void buyingAnUpgradeWithoutTheUpgradeNodeIsRefused() {
        final PlayerMock shopper = this.player("perm_upgrade_denied", "!essence.spawner.upgrade");
        final Block block = this.freeBlock();
        this.ess.getSpawners().set(block.getLocation(), EntityType.ZOMBIE, 100,
                shopper.getUniqueId().toString());
        final SpawnerUpgradeMenu menu = SpawnerUpgradeMenu.build(this.ess, shopper, block.getLocation());
        assertNotNull(menu, "the fixture never built the upgrade screen");
        shopper.openInventory(menu.getInventory());
        final InventoryClickEvent click = new InventoryClickEvent(shopper.getOpenInventory(),
                InventoryType.SlotType.CONTAINER, SpawnerUpgradeMenu.SLOT_NEXT, ClickType.LEFT,
                InventoryAction.PICKUP_ALL);

        Essence.TESTING = false;
        try {
            new SpawnerUpgradeListener(this.ess).onInventoryClick(click);
        } finally {
            Essence.TESTING = true;
        }

        final String told = this.drain(shopper);
        assertTrue(told.contains("essence.spawner.upgrade"),
                "the upgrade refusal did not name essence.spawner.upgrade: " + told);
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name + ++this.serial);
        for (final String node : nodes) {
            final boolean granted = !node.startsWith("!");
            this.attachments.add(player.addAttachment(this.ess,
                    granted ? node : node.substring(1), granted));
        }
        return player;
    }

    private Block freeBlock() {
        final int offset = ++this.serial * 4;
        this.world.loadChunk(offset >> 4, offset >> 4);
        final Block block = this.world.getBlockAt(offset, 64, offset);
        block.setType(Material.SPAWNER);
        this.world.getBlockAt(offset, 63, offset).setType(Material.STONE);
        return block;
    }

    private BlockPlaceEvent place(final Block block, final PlayerMock player) {
        final Block against = this.world.getBlockAt(block.getX(), block.getY() - 1, block.getZ());
        final BlockPlaceEvent event = new BlockPlaceEvent(block, against.getState(), against,
                this.spawnerItem(player), player, true, EquipmentSlot.HAND);
        Essence.TESTING = false;
        try {
            this.listener.onPlace(event);
        } finally {
            Essence.TESTING = true;
        }
        return event;
    }

    private BlockBreakEvent mining(final Block block, final PlayerMock player) {
        final BlockBreakEvent event = new BlockBreakEvent(block, player);
        Essence.TESTING = false;
        try {
            this.listener.onBreak(event);
        } finally {
            Essence.TESTING = true;
        }
        return event;
    }

    private ItemStack spawnerItem(final PlayerMock owner) {
        final ItemStack item = new ItemStack(Material.SPAWNER);
        final ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(TYPE_KEY, PersistentDataType.STRING, EntityType.ZOMBIE.name());
        meta.getPersistentDataContainer().set(OWNER_KEY, PersistentDataType.STRING,
                owner.getUniqueId().toString());
        item.setItemMeta(meta);
        return item;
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

    private void writeConfig(final String path, final Object value) {
        final File file = this.configFile();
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
