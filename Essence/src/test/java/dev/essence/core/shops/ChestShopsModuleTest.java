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
package dev.essence.core.shops;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the chest-shop module: looking at a chest and running {@code /chestshop create <price>} while holding the item
 * writes a shop for that chest; right-clicking a shop chest sells one item out of the chest to the buyer, pays the
 * owner the price minus the tax, and cancels the vanilla interaction; a buyer who cannot afford the price is refused
 * and the chest keeps its stock; and the {@code modules.chest-shops.enabled} switch stops the sale while it is off.
 *
 * <p>One plugin load for the class; each case clears the chest, the shop file and restores the shipped config.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ChestShopsModuleTest {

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
        this.world = this.server.addSimpleWorld("shopworld");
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
        this.world.getBlockAt(10, 64, 10).setType(Material.AIR);
        try {
            Files.deleteIfExists(shopsFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear chest-shops.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void creatingAShopFromALookedAtChestWritesTheShop() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_one", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            final List<String> ids = shopIds();
            assertEquals(1, ids.size(), "creating a shop wrote " + ids.size() + " shops to chest-shops.yml");
            assertEquals(100.0D, shops().getDouble(ids.get(0) + ".price"), 0.001D,
                    "the shop stored a different price than the one asked for");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void buyingFromAShopPaysTheOwnerAndTakesOneItem() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_two", "1000");
        final PlayerMock buyer = addPlayer("shop_buyer_two", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(buyer, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");
            final Block chest = this.world.getBlockAt(10, 64, 10);
            stock(chest, Material.DIAMOND, 2);

            final PlayerInteractEvent event = interact(buyer, chest);

            assertTrue(event.isCancelled(), "right-clicking a shop chest did not cancel the vanilla interaction");
            assertEquals(0, money(buyer).compareTo(new BigDecimal("900")),
                    "the buyer paid something other than the price: " + money(buyer));
            assertEquals(0, money(owner).compareTo(new BigDecimal("1095")),
                    "the owner was credited something other than the price minus the 5% tax: " + money(owner));
            assertEquals(1, countIn(buyer.getInventory(), Material.DIAMOND),
                    "the buyer did not receive the bought item");
            assertEquals(1, countIn(chestInventory(chest), Material.DIAMOND),
                    "the chest did not lose exactly one item");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aBuyerWhoCannotAffordIsRefusedAndTheChestKeepsItsStock() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_three", "1000");
        final PlayerMock buyer = addPlayer("shop_buyer_three", "50");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(buyer, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");
            final Block chest = this.world.getBlockAt(10, 64, 10);
            stock(chest, Material.DIAMOND, 2);

            interact(buyer, chest);

            assertEquals(0, money(buyer).compareTo(new BigDecimal("50")),
                    "a buyer who could not afford the price was charged: " + money(buyer));
            assertEquals(0, money(owner).compareTo(new BigDecimal("1000")),
                    "the owner was paid for a sale that did not complete: " + money(owner));
            assertEquals(0, countIn(buyer.getInventory(), Material.DIAMOND),
                    "the buyer received the item without paying for it");
            assertEquals(2, countIn(chestInventory(chest), Material.DIAMOND),
                    "the refused sale took stock out of the chest");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theChestShopsModuleToggleGatesBuying() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_four", "1000");
        final PlayerMock buyer = addPlayer("shop_buyer_four", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(buyer, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            writeModuleEnabled("chest-shops", false);
            this.ess.reload();
            final Block chest = this.world.getBlockAt(10, 64, 10);
            stock(chest, Material.DIAMOND, 2);

            interact(buyer, chest);
            assertEquals(0, money(buyer).compareTo(new BigDecimal("1000")),
                    "a sale ran while the chest-shops module was switched off: " + money(buyer));
            assertEquals(2, countIn(chestInventory(chest), Material.DIAMOND),
                    "a sale took stock while the chest-shops module was switched off");

            writeModuleEnabled("chest-shops", true);
            this.ess.reload();
            interact(buyer, chest);
            assertEquals(0, money(buyer).compareTo(new BigDecimal("900")),
                    "turning the chest-shops module back on did not let the shop sell: " + money(buyer));
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theOwnerCannotBuyFromTheirOwnShop() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_five", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(owner, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");
            final Block chest = this.world.getBlockAt(10, 64, 10);
            stock(chest, Material.DIAMOND, 2);

            interact(owner, chest);

            assertEquals(0, money(owner).compareTo(new BigDecimal("1000")),
                    "the owner was charged for their own shop: " + money(owner));
            assertEquals(2, countIn(chestInventory(chest), Material.DIAMOND),
                    "the owner's own shop sold a item to its owner");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anEmptyChestRefusesTheSale() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_six", "1000");
        final PlayerMock buyer = addPlayer("shop_buyer_six", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(buyer, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");

            interact(buyer, this.world.getBlockAt(10, 64, 10));

            assertEquals(0, money(buyer).compareTo(new BigDecimal("1000")),
                    "an empty shop charged the buyer anyway: " + money(buyer));
            assertEquals(0, countIn(buyer.getInventory(), Material.DIAMOND),
                    "an empty shop handed over an item it did not hold");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theRemoveActionDropsTheShop() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_seven", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");

            dispatch(owner, "chestshop remove");

            assertEquals(0, shopIds().size(), "/chestshop remove left the shop in chest-shops.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void breakingTheShopChestDropsTheShop() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_eight", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(owner, "essence.build");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");

            this.server.getPluginManager().callEvent(
                    new BlockBreakEvent(this.world.getBlockAt(10, 64, 10), owner));

            assertEquals(0, shopIds().size(), "breaking the chest left its shop in chest-shops.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aPlainDiamondInTheChestDoesNotStockARenamedShop() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_nine", "1000");
        final PlayerMock buyer = addPlayer("shop_buyer_nine", "1000");
        faceChest(owner);
        final ItemStack named = new ItemStack(Material.DIAMOND, 1);
        final ItemMeta meta = named.getItemMeta();
        meta.setDisplayName("Special");
        named.setItemMeta(meta);
        owner.getInventory().setItemInMainHand(named);
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(buyer, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");
            final Block chest = this.world.getBlockAt(10, 64, 10);
            stock(chest, Material.DIAMOND, 2);

            interact(buyer, chest);

            assertEquals(0, money(buyer).compareTo(new BigDecimal("1000")),
                    "a shop selling a renamed diamond sold a plain one from the chest: " + money(buyer));
            assertEquals(2, countIn(chestInventory(chest), Material.DIAMOND),
                    "the chest lost a plain diamond that was not the item on sale");
            assertEquals(0, countIn(buyer.getInventory(), Material.DIAMOND),
                    "the buyer walked away with a plain diamond the shop did not sell");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedCreditLeavesTheBuyerTheirMoneyAndTheChestItsStock() throws Exception {
        final PlayerMock owner = addPlayer("shop_owner_ten", "1000");
        final PlayerMock buyer = addPlayer("shop_buyer_ten", "1000");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(buyer, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            assertEquals(1, shopIds().size(), "the fixture never created a shop, so this case proves nothing");
            final Block chest = this.world.getBlockAt(10, 64, 10);
            stock(chest, Material.DIAMOND, 2);
            final File sellerFile = userFile(this.ess.getUser(owner));
            replaceWithDirectory(sellerFile);
            try {
                interact(buyer, chest);
            } finally {
                restoreFile(sellerFile);
            }

            assertEquals(0, money(buyer).compareTo(new BigDecimal("1000")),
                    "a sale whose credit was refused still charged the buyer: " + money(buyer));
            assertEquals(0, money(owner).compareTo(new BigDecimal("1000")),
                    "a refused credit credited the seller: " + money(owner));
            assertEquals(2, countIn(chestInventory(chest), Material.DIAMOND),
                    "a refused sale left the chest a diamond short");
            assertEquals(0, countIn(buyer.getInventory(), Material.DIAMOND),
                    "a refused sale handed the item over anyway");
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock addPlayer(final String name, final String money) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        final User user = this.ess.getUser(player);
        user.setMoney(new BigDecimal(money));
        return player;
    }

    private void granted(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    /** Stands the player one block west of the chest, looking down-east straight at it. */
    private void faceChest(final PlayerMock player) {
        player.teleport(new Location(this.world, 9.5D, 64.0D, 10.5D, -90.0F, 45.0F));
    }

    private void placeChest() {
        this.world.getBlockAt(10, 64, 10).setType(Material.CHEST);
    }

    private static void stock(final Block chest, final Material material, final int amount) {
        chestInventory(chest).addItem(new ItemStack(material, amount));
    }

    private static Inventory chestInventory(final Block chest) {
        return ((Chest) chest.getState()).getInventory();
    }

    private PlayerInteractEvent interact(final PlayerMock player, final Block chest) {
        final PlayerInteractEvent event = new PlayerInteractEvent(player, Action.RIGHT_CLICK_BLOCK,
                new ItemStack(Material.AIR), chest, BlockFace.UP);
        this.server.getPluginManager().callEvent(event);
        return event;
    }

    private static int countIn(final Inventory inventory, final Material material) {
        int count = 0;
        for (final ItemStack stack : inventory.getContents()) {
            if (stack != null && stack.getType() == material) {
                count += stack.getAmount();
            }
        }
        return count;
    }

    private BigDecimal money(final PlayerMock player) {
        return this.ess.getUser(player).getMoney();
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private File shopsFile() {
        return new File(this.ess.getDataFolder(), "chest-shops.yml");
    }

    private ConfigurationSection shops() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(shopsFile());
        final ConfigurationSection shops = config.getConfigurationSection("chest-shops.shops");
        assertNotNull(shops, "chest-shops.yml holds no chest-shops.shops section");
        return shops;
    }

    private List<String> shopIds() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(shopsFile());
        final ConfigurationSection shops = config.getConfigurationSection("chest-shops.shops");
        if (shops == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(shops.getKeys(false));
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

    private File userFile(final User user) {
        return new File(new File(this.ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    /** Stands a directory where the player's data file goes, so every write to it is refused. */
    private static void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    private static void restoreFile(final File file) {
        assertTrue(!file.exists() || file.delete(),
                "the directory standing in for the data file could not be removed: " + file);
        EssenceConfiguration.flushPendingWrites();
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
