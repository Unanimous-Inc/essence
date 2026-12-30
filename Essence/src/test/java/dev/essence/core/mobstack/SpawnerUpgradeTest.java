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
import dev.essence.core.User;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Zombie;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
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
import org.mockito.Mockito;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the spawner upgrade tiers: a tier bought with money or with items is stored on the spawner and carried on its
 * dropped item, a player who cannot pay is refused with nothing written and nothing charged, the tier speeds the
 * cycle and raises the alive cap, and a switched-off module refuses the upgrade screen.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnerUpgradeTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private SpawnerBlockListener blocks;
    private SpawnerUpgradeListener upgrades;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("upgradeWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.blocks = new SpawnerBlockListener(this.ess);
        this.upgrades = new SpawnerUpgradeListener(this.ess);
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
            Files.deleteIfExists(new File(this.ess.getDataFolder(), "spawners.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear spawners.yml for the next case", ex);
        }
        this.ess.getSpawners().reloadConfig();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void theFirstTierIsBoughtWithMoneyAndStoredOnTheSpawner() throws Exception {
        final Block block = this.spawnerBlock(40, 64, 40);
        this.register(block);
        final PlayerMock player = this.server.addPlayer("buyer_money");
        this.fund(player, 6000.0D);

        final SpawnerUpgrades.Result result = this.ess.getUpgrades().buy(player, block.getLocation());

        assertEquals(SpawnerUpgrades.Result.BOUGHT, result,
                "a player holding 6000 could not buy the 5000 tier: " + this.storeText());
        assertEquals(1, this.storedTier(block), "the bought tier never reached spawners.yml: " + this.storeText());
        assertEquals(1, this.ess.getSpawners().at(block.getLocation()).getTier(),
                "the store still serves the old tier after the purchase");
        assertEquals(0, this.ess.getUser(player).getMoney().compareTo(BigDecimal.valueOf(1000.0D)),
                "the purchase did not take exactly the tier's price: " + this.ess.getUser(player).getMoney());
    }

    @Test
    public void aPlayerWhoCannotPayIsRefusedWithNothingWrittenOrCharged() throws Exception {
        final Block block = this.spawnerBlock(80, 64, 80);
        this.register(block);
        final PlayerMock player = this.server.addPlayer("buyer_broke");
        this.fund(player, 100.0D);
        final byte[] before = Files.readAllBytes(this.storeFile().toPath());

        final SpawnerUpgrades.Result result = this.ess.getUpgrades().buy(player, block.getLocation());

        assertEquals(SpawnerUpgrades.Result.CANNOT_PAY, result,
                "a player holding 100 bought a 5000 tier");
        assertEquals(0, this.storedTier(block), "a refused purchase still wrote a tier: " + this.storeText());
        assertEquals(0, this.ess.getUser(player).getMoney().compareTo(BigDecimal.valueOf(100.0D)),
                "a refused purchase still charged the player: " + this.ess.getUser(player).getMoney());
        assertTrue(java.util.Arrays.equals(before, Files.readAllBytes(this.storeFile().toPath())),
                "a refused purchase changed spawners.yml");
    }

    @Test
    public void aTierPricedInItemsTakesTheItemsAndRefusesWhenShort() throws Exception {
        writeConfig("mobstack.spawner.upgrades.tiers.1.item", "DIAMOND");
        writeConfig("mobstack.spawner.upgrades.tiers.1.item-amount", 2);
        this.ess.reload();
        final Block block = this.spawnerBlock(120, 64, 120);
        this.register(block);
        final PlayerMock player = this.server.addPlayer("buyer_items");
        player.getInventory().addItem(new ItemStack(Material.DIAMOND, 1));

        assertEquals(SpawnerUpgrades.Result.CANNOT_PAY, this.ess.getUpgrades().buy(player, block.getLocation()),
                "one diamond bought a two-diamond tier");
        assertEquals(0, this.storedTier(block), "a short item payment still wrote a tier: " + this.storeText());
        assertEquals(1, player.getInventory().getItem(0) == null ? 0 : player.getInventory().getItem(0).getAmount(),
                "a refused item payment still took the diamond");

        player.getInventory().addItem(new ItemStack(Material.DIAMOND, 1));
        assertEquals(SpawnerUpgrades.Result.BOUGHT, this.ess.getUpgrades().buy(player, block.getLocation()),
                "two diamonds could not buy the two-diamond tier");
        assertEquals(1, this.storedTier(block), "the item-bought tier never reached spawners.yml");
        final int left = player.getInventory().getItem(0) == null ? 0 : player.getInventory().getItem(0).getAmount();
        assertEquals(0, left, "the item price was not taken from the buyer: " + left + " diamonds left");
    }

    @Test
    public void anUpgradedSpawnerDropsAnItemCarryingItsTier() throws Exception {
        final Block block = this.spawnerBlock(160, 64, 160);
        this.register(block);
        this.ess.getSpawners().upgrade(block.getLocation(), 1);
        final PlayerMock player = this.server.addPlayer("buyer_miner");

        player.addAttachment(this.ess, SpawnerAccess.BREAK, true);
        Essence.TESTING = false;
        try {
            this.blocks.onBreak(new BlockBreakEvent(block, player));
        } finally {
            Essence.TESTING = true;
        }

        final Collection<Item> drops = this.world.getEntitiesByClass(Item.class);
        assertEquals(1, drops.size(), "mining an upgraded spawner dropped " + drops.size() + " items");
        final ItemStack stack = drops.iterator().next().getItemStack();
        final ItemMeta meta = stack.getItemMeta();
        assertNotNull(meta, "the dropped spawner item carries no meta");
        assertEquals(Integer.valueOf(1), meta.getPersistentDataContainer().get(SpawnerBlockListener.TIER_KEY,
                PersistentDataType.INTEGER), "the dropped spawner item lost its tier");
        final List<String> lore = meta.getLore();
        assertNotNull(lore, "the upgraded spawner item carries no lore");
        assertTrue(String.join(" ", lore).contains("Tier") && String.join(" ", lore).contains("1"),
                "the dropped spawner item does not name its tier: " + lore);
    }

    @Test
    public void theTierSpeedsTheCycleAndRaisesTheAliveCap() {
        final SpawnerRules rules = new SpawnerRules(this.ess);

        assertEquals(100, rules.effectiveInterval(100, 1, 0),
                "a plain spawner does not run at its base interval");
        assertEquals(80, rules.effectiveInterval(100, 1, 2),
                "tier 2 (20 percent) did not shave the 100-tick cycle to 80");
        assertEquals(72, rules.effectiveInterval(100, 2, 2),
                "a stack of two at tier 2 did not run at 72 ticks (90, then 20 percent off)");

        assertEquals(16, rules.capacity(0), "the base alive cap is not max-mobs");
        assertEquals(32, rules.capacity(2), "tier 2 did not raise the alive cap to its capacity of 32");
    }

    @Test
    public void anUpgradedSpawnersMobDropsMore() {
        writeConfig("mobstack.spawner.drops.ZOMBIE", Collections.singletonList("ROTTEN_FLESH:1"));
        this.ess.reload();
        final Block block = this.spawnerBlock(240, 64, 240);
        this.register(block);
        this.ess.getSpawners().upgrade(block.getLocation(), 3);
        this.ess.getSpawnerRunner().run(1000L);
        final Collection<Zombie> spawned = this.world.getEntitiesByClass(Zombie.class);
        assertEquals(1, spawned.size(), "the upgraded spawner spawned " + spawned.size() + " mobs instead of one");
        final List<ItemStack> drops = new ArrayList<>();
        final EntityDeathEvent death = Mockito.mock(EntityDeathEvent.class);
        Mockito.when(death.getEntity()).thenReturn(spawned.iterator().next());
        Mockito.when(death.getDrops()).thenReturn(drops);

        new SpawnerDropListener(this.ess).onDeath(death);

        assertEquals(1, drops.size(), "the tier's mob dropped " + drops.size() + " stacks instead of one");
        assertEquals(2, drops.get(0).getAmount(),
                "tier 3 (drop-multiplier 2.0) did not double the table's single drop: " + drops.get(0).getAmount());
    }

    @Test
    public void theUpgradeScreenOpensOnARightClickAndRefusesALockedModule() throws Exception {
        final Block block = this.spawnerBlock(200, 64, 200);
        this.register(block);
        final PlayerMock player = this.server.addPlayer("screen_viewer");

        Essence.TESTING = false;
        try {
            this.rightClick(player, block);
            final Inventory open = player.getOpenInventory().getTopInventory();
            assertTrue(open.getHolder() instanceof SpawnerUpgradeMenu,
                    "right-clicking a registered spawner did not open the upgrade screen: " + open.getHolder());
            assertNotNull(open.getItem(SpawnerUpgradeMenu.SLOT_NEXT),
                    "the upgrade screen offers no next-tier entry");
        } finally {
            Essence.TESTING = true;
        }

        writeConfig("modules.mobstack.enabled", Boolean.FALSE);
        this.ess.reload();
        player.closeInventory();
        Essence.TESTING = false;
        try {
            this.rightClick(player, block);
            final Inventory locked = player.getOpenInventory().getTopInventory();
            assertFalse(locked != null && locked.getHolder() instanceof SpawnerUpgradeMenu,
                    "a switched-off mobstack module still opened the upgrade screen");
        } finally {
            Essence.TESTING = true;
        }
    }

    private void rightClick(final PlayerMock player, final Block block) {
        final PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK, null, block,
                BlockFace.UP, EquipmentSlot.HAND);
        this.upgrades.onInteract(event);
    }

    private void register(final Block block) {
        this.ess.getSpawners().set(block.getLocation(), EntityType.ZOMBIE, 100, "owner");
    }

    private void fund(final PlayerMock player, final double amount) throws Exception {
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.valueOf(amount));
    }

    private Block spawnerBlock(final int x, final int y, final int z) {
        final Block block = this.world.getBlockAt(x, y, z);
        block.setType(Material.SPAWNER);
        this.world.loadChunk(x >> 4, z >> 4);
        return block;
    }

    private int storedTier(final Block block) {
        final YamlConfiguration written = YamlConfiguration.loadConfiguration(this.storeFile());
        final String key = SpawnerEntry.keyOf(block.getLocation());
        return written.getInt("spawners." + key + ".tier", 0);
    }

    private String storeText() {
        return YamlConfiguration.loadConfiguration(this.storeFile()).saveToString();
    }

    private File storeFile() {
        return new File(this.ess.getDataFolder(), "spawners.yml");
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(this.configFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(this.configFile().toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped config.yml", ex);
        }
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
}
