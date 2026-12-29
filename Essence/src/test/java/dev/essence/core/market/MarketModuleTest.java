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
package dev.essence.core.market;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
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
 * Pins the player market: selling the item in hand writes a listing; buying pays the seller the price minus the tax
 * and hands the item over; a listing whose permission the buyer lacks is hidden and cannot be bought; a second buy
 * inside the cooldown is refused and told how long to wait; the {@code modules.market.enabled} switch stops selling;
 * and a refused market file write leaves the seller their item, the fee and the buyer their money.
 *
 * <p>One plugin load for the class; each case deletes the market file and restores the shipped config.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MarketModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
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
        final File file = marketFile();
        if (file.isDirectory()) {
            file.delete();
        }
        try {
            Files.deleteIfExists(marketFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear market.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void sellingTheItemInHandWritesAListing() throws Exception {
        final PlayerMock seller = addPlayer("market_seller_one", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            final List<String> ids = listingIds();
            assertEquals(1, ids.size(), "selling wrote " + ids.size() + " listings to market.yml");
            assertEquals(Material.AIR, seller.getInventory().getItemInMainHand().getType(),
                    "the sold stack stayed in the seller's hand");
            assertEquals(100.0D, listings().getDouble(ids.get(0) + ".price"), 0.001D,
                    "the listing stored a different price than the one asked for");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void buyingMovesTheItemAndTheMoney() throws Exception {
        final PlayerMock seller = addPlayer("market_seller_two", "1000");
        final PlayerMock buyer = addPlayer("market_buyer_two", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        granted(buyer, "essence.market");
        granted(buyer, "essence.market.use");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            final List<String> ids = listingIds();
            assertEquals(1, ids.size(), "the fixture never listed the item, so this case proves nothing");

            dispatch(buyer, "market buy " + ids.get(0));

            assertEquals(0, money(buyer).compareTo(new BigDecimal("900")),
                    "the buyer paid something other than the price: " + money(buyer));
            assertEquals(0, money(seller).compareTo(new BigDecimal("1095")),
                    "the seller was credited something other than the price minus the 5% tax: " + money(seller));
            assertEquals(3, countDiamonds(buyer), "the buyer did not receive the listed item");
            assertEquals(0, listingIds().size(), "the bought listing is still in market.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aListingWithAPermissionIsHiddenFromPlayersWithoutIt() throws Exception {
        final PlayerMock seller = addPlayer("market_seller_three", "1000");
        final PlayerMock denied = addPlayer("market_buyer_three", "1000");
        final PlayerMock allowed = addPlayer("market_buyer_three_vip", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        granted(denied, "essence.market");
        granted(denied, "essence.market.use");
        granted(allowed, "essence.market");
        granted(allowed, "essence.market.use");
        granted(allowed, "essence.market.vip");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            final List<String> ids = listingIds();
            assertEquals(1, ids.size(), "the fixture never listed the item, so this case proves nothing");
            dispatch(seller, "market permission " + ids.get(0) + " essence.market.vip");

            dispatch(denied, "market buy " + ids.get(0));
            assertEquals(0, money(denied).compareTo(new BigDecimal("1000")),
                    "a buyer without the listing's permission was charged: " + money(denied));
            assertEquals(1, listingIds().size(), "a refused buyer removed the listing from market.yml");

            dispatch(allowed, "market buy " + ids.get(0));
            assertEquals(0, money(allowed).compareTo(new BigDecimal("900")),
                    "a buyer holding the listing's permission could not buy: " + money(allowed));
            assertEquals(1, countDiamonds(allowed), "the permitted buyer did not receive the item");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSecondBuyInsideTheCooldownIsRefusedAndToldHowLongToWait() throws Exception {
        final PlayerMock seller = addPlayer("market_seller_four", "1000");
        final PlayerMock buyer = addPlayer("market_buyer_four", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        granted(buyer, "essence.market");
        granted(buyer, "essence.market.use");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            final String first = listingIds().get(0);
            seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
            dispatch(seller, "market sell 100");
            final List<String> ids = listingIds();
            assertEquals(2, ids.size(), "the fixture never listed both items, so this case proves nothing");
            final String second = first.equals(ids.get(0)) ? ids.get(1) : ids.get(0);

            dispatch(buyer, "market buy " + first);
            assertEquals(0, money(buyer).compareTo(new BigDecimal("900")),
                    "the first buy was refused, so the cooldown case proves nothing: " + money(buyer));

            drain(buyer);
            dispatch(buyer, "market buy " + second);
            assertEquals(0, money(buyer).compareTo(new BigDecimal("900")),
                    "the buyer was charged again inside the cooldown: " + money(buyer));
            assertEquals(1, listingIds().size(), "the second buy removed its listing inside the cooldown");
            final String told = drain(buyer);
            assertTrue(told.contains("5s"), "the buyer was not told how long the cooldown lasts in the shared shape: " + told);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theMarketModuleToggleGatesSelling() throws Exception {
        final PlayerMock seller = addPlayer("market_seller_five", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        writeModuleEnabled("market", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            assertEquals(0, listingIds().size(), "a listing was written while the market module was switched off");
            assertEquals(Material.DIAMOND, seller.getInventory().getItemInMainHand().getType(),
                    "the item left the seller's hand while the market module was switched off");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteLeavesTheItemAndTheFeeWithTheSeller() throws Exception {
        final PlayerMock seller = addPlayer("market_seller_six", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        writeConfigNumber("market.listing-fee-percent", 10.0D);
        this.ess.reload();
        replaceMarketFileWithDirectory();

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            assertEquals(Material.DIAMOND, seller.getInventory().getItemInMainHand().getType(),
                    "a refused listing write took the item out of the seller's hand");
            assertEquals(0, money(seller).compareTo(new BigDecimal("1000")),
                    "a refused listing write took the listing fee anyway: " + money(seller));
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedListingRemovalLeavesTheBuyerTheirMoney() throws Exception {
        final PlayerMock seller = addPlayer("market_seller_seven", "1000");
        final PlayerMock buyer = addPlayer("market_buyer_seven", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        granted(buyer, "essence.market");
        granted(buyer, "essence.market.use");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            final String listing = listingIds().get(0);
            replaceMarketFileWithDirectory();
            dispatch(buyer, "market buy " + listing);
            assertEquals(0, money(buyer).compareTo(new BigDecimal("1000")),
                    "a refused listing removal still charged the buyer: " + money(buyer));
            assertEquals(0, money(seller).compareTo(new BigDecimal("1000")),
                    "a refused listing removal credited the seller: " + money(seller));
            assertEquals(0, countDiamonds(buyer), "a refused listing removal handed the item over anyway");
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

    private static int countDiamonds(final PlayerMock player) {
        int count = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.DIAMOND) {
                count += stack.getAmount();
            }
        }
        return count;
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

    private BigDecimal money(final PlayerMock player) {
        return this.ess.getUser(player).getMoney();
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private File marketFile() {
        return new File(this.ess.getDataFolder(), "market.yml");
    }

    private ConfigurationSection listings() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(marketFile());
        final ConfigurationSection listings = config.getConfigurationSection("market.listings");
        assertNotNull(listings, "market.yml holds no market.listings section");
        return listings;
    }

    private List<String> listingIds() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(marketFile());
        final ConfigurationSection listings = config.getConfigurationSection("market.listings");
        if (listings == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(listings.getKeys(false));
    }

    private void replaceMarketFileWithDirectory() {
        final File file = marketFile();
        if (file.exists()) {
            file.delete();
        }
        if (!file.mkdir()) {
            throw new AssertionError("could not stand a directory where market.yml goes");
        }
    }

    private void writeConfigNumber(final String path, final double value) {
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
