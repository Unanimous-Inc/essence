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
package dev.essence.core.auction;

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
 * Pins the auction-house module: selling the item in hand writes a listing and takes the item; buying transfers the
 * item to the buyer and the money to the seller; a buyer who cannot afford the price is refused and the listing stays;
 * and the {@code modules.auction-house.enabled} switch keeps the command from listing anything while it is off.
 *
 * <p>One plugin load for the class; each case clears the auction file and restores the shipped config afterwards.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AuctionHouseModuleTest {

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
        try {
            Files.deleteIfExists(auctionFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear auction-house.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void sellingTheItemInHandWritesAListing() throws Exception {
        final PlayerMock seller = addSeller("ah_seller_one");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller);

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 100");
            final List<String> ids = listingIds();
            assertEquals(1, ids.size(), "selling wrote " + ids.size() + " listings to auction-house.yml");
            assertTrue(seller.getInventory().getItemInMainHand().getType() == Material.AIR,
                    "the sold stack stayed in the seller's hand");
            assertEquals(100.0D, listings().getDouble(ids.get(0) + ".price"), 0.001D,
                    "the listing stored a different price than the one asked for");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void buyingMovesTheItemAndTheMoney() throws Exception {
        final PlayerMock seller = addSeller("ah_seller_two");
        final PlayerMock buyer = addBuyer("ah_buyer_two");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller);
        granted(buyer);

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 250");
            final List<String> ids = listingIds();
            assertEquals(1, ids.size(), "the fixture never listed the item, so this case proves nothing");
            final String listing = ids.get(0);

            dispatch(buyer, "ah buy " + listing);

            assertEquals(0, buyerMoney(buyer).compareTo(new BigDecimal("750")),
                    "the buyer paid something other than the price: " + buyerMoney(buyer));
            assertEquals(0, sellerMoney(seller).compareTo(new BigDecimal("1250")),
                    "the seller was credited something other than the price: " + sellerMoney(seller));
            assertEquals(3, countDiamonds(buyer), "the buyer did not receive the listed item");
            assertEquals(0, listingIds().size(), "the bought listing is still in auction-house.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aBuyerWhoCannotAffordTheListingIsRefused() throws Exception {
        final PlayerMock seller = addSeller("ah_seller_three");
        final PlayerMock buyer = addBuyer("ah_buyer_three");
        this.ess.getUser(buyer).setMoney(new BigDecimal("100"));
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller);
        granted(buyer);

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 250");
            final List<String> ids = listingIds();
            assertEquals(1, ids.size(), "the fixture never listed the item, so this case proves nothing");

            dispatch(buyer, "ah buy " + ids.get(0));

            assertEquals(0, buyerMoney(buyer).compareTo(new BigDecimal("100")),
                    "a buyer who could not afford the price was charged: " + buyerMoney(buyer));
            assertEquals(0, sellerMoney(seller).compareTo(new BigDecimal("1000")),
                    "the seller was paid for a sale that did not complete: " + sellerMoney(seller));
            assertEquals(0, countDiamonds(buyer), "the buyer received the item without paying for it");
            assertEquals(1, listingIds().size(), "the refused sale removed the listing from auction-house.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theAuctionHouseModuleToggleGatesListing() throws Exception {
        final PlayerMock seller = addSeller("ah_seller_four");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller);
        writeModuleEnabled("auction-house", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 100");
            assertEquals(0, listingIds().size(),
                    "a listing was written while the auction-house module was switched off");
            assertEquals(Material.DIAMOND, seller.getInventory().getItemInMainHand().getType(),
                    "the item left the seller's hand while the auction-house module was switched off");

            writeModuleEnabled("auction-house", true);
            this.ess.reload();
            dispatch(seller, "ah sell 100");
            assertEquals(1, listingIds().size(),
                    "turning the auction-house module back on did not let the item be listed");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteLeavesTheItemAndTheFeeWithTheSeller() throws Exception {
        final PlayerMock seller = addSeller("ah_seller_five");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller);
        writeConfigNumber("auction-house.listing-fee-percent", 10.0D);
        this.ess.reload();
        replaceAuctionFileWithDirectory();

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 100");
            assertEquals(Material.DIAMOND, seller.getInventory().getItemInMainHand().getType(),
                    "a refused listing write took the item out of the seller's hand");
            assertEquals(0, sellerMoney(seller).compareTo(new BigDecimal("1000")),
                    "a refused listing write took the listing fee anyway: " + sellerMoney(seller));
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedRemoveLeavesTheBuyersBalanceUntouched() throws Exception {
        final PlayerMock seller = addSeller("ah_seller_six");
        final PlayerMock buyer = addBuyer("ah_buyer_six");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 3));
        granted(seller);
        granted(buyer);

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 250");
            final List<String> ids = listingIds();
            assertEquals(1, ids.size(), "the fixture never listed the item, so this case proves nothing");
            replaceAuctionFileWithDirectory();

            dispatch(buyer, "ah buy " + ids.get(0));

            assertEquals(0, buyerMoney(buyer).compareTo(new BigDecimal("1000")),
                    "a refused listing removal charged the buyer anyway: " + buyerMoney(buyer));
            assertEquals(0, sellerMoney(seller).compareTo(new BigDecimal("1000")),
                    "a refused listing removal paid the seller anyway: " + sellerMoney(seller));
            assertEquals(0, countDiamonds(buyer), "a refused listing removal handed the item over anyway");
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock addSeller(final String name) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player).setMoney(new BigDecimal("1000"));
        return player;
    }

    private PlayerMock addBuyer(final String name) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player).setMoney(new BigDecimal("1000"));
        return player;
    }

    private void granted(final PlayerMock player) {
        this.attachments.add(player.addAttachment(this.ess, "essence.ah", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.auctionhouse.use", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.auctionhouse.sell", true));
    }

    private BigDecimal buyerMoney(final PlayerMock player) {
        final User user = this.ess.getUser(player);
        return user.getMoney();
    }

    private BigDecimal sellerMoney(final PlayerMock player) {
        final User user = this.ess.getUser(player);
        return user.getMoney();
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

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private File auctionFile() {
        return new File(this.ess.getDataFolder(), "auction-house.yml");
    }

    private ConfigurationSection listings() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(auctionFile());
        final ConfigurationSection listings = config.getConfigurationSection("auction-house.listings");
        assertNotNull(listings, "auction-house.yml holds no auction-house.listings section");
        return listings;
    }

    private List<String> listingIds() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(auctionFile());
        final ConfigurationSection listings = config.getConfigurationSection("auction-house.listings");
        if (listings == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(listings.getKeys(false));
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

    private void replaceAuctionFileWithDirectory() {
        final File file = auctionFile();
        if (file.exists()) {
            file.delete();
        }
        if (!file.mkdir()) {
            throw new AssertionError("could not stand a directory where auction-house.yml goes");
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
