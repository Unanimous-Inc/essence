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

/**
 * Pins the market's refusal and return paths around the sale: the listing fee leaves the seller only once the
 * listing is written, the lot limit stops a seller from listing past it, cancelling hands the item back, a seller
 * cannot buy their own listing, and a listing that ran out of time can be claimed.
 *
 * <p>One plugin load for the class; each case deletes the market file and restores the shipped config.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MarketRulesTest {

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
    public void theListingFeeLeavesTheSellerOnceTheListingIsWritten() throws Exception {
        final PlayerMock seller = addPlayer("market_fee_seller", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        writeConfigNumber("market.listing-fee-percent", 10.0D);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            assertEquals(1, listingIds().size(), "the sale wrote " + listingIds().size() + " listings");
            assertEquals(0, money(seller).compareTo(new BigDecimal("990")),
                    "the seller was charged something other than the 10% listing fee: " + money(seller));
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theLotLimitRefusesOneListingPastIt() throws Exception {
        final PlayerMock seller = addPlayer("market_limit_seller", "1000");
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        writeConfigNumber("market.max-lots-per-player", 1.0D);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
            dispatch(seller, "market sell 100");
            assertEquals(1, listingIds().size(), "the fixture never wrote the first listing");

            seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
            dispatch(seller, "market sell 100");
            assertEquals(1, listingIds().size(), "a listing past the lot limit was written to market.yml");
            assertEquals(Material.DIAMOND, seller.getInventory().getItemInMainHand().getType(),
                    "the refused listing took the item out of the seller's hand");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void cancellingHandsTheItemBackToTheSeller() throws Exception {
        final PlayerMock seller = addPlayer("market_cancel_seller", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 2));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            assertEquals(1, listingIds().size(), "the fixture never wrote the listing");
            final String id = listingIds().get(0);

            dispatch(seller, "market cancel " + id);
            assertEquals(0, listingIds().size(), "the cancelled listing is still in market.yml");
            assertEquals(2, countDiamonds(seller), "the cancelled item did not come back to the seller");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSellerCannotBuyTheirOwnListing() throws Exception {
        final PlayerMock seller = addPlayer("market_own_seller", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        granted(seller, "essence.market.use");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            assertEquals(1, listingIds().size(), "the fixture never wrote the listing");
            final String id = listingIds().get(0);

            dispatch(seller, "market buy " + id);
            assertEquals(0, money(seller).compareTo(new BigDecimal("1000")),
                    "the seller was charged for their own listing: " + money(seller));
            assertEquals(1, listingIds().size(), "buying their own listing removed it from market.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anExpiredListingIsClaimedBackByItsSeller() throws Exception {
        final PlayerMock seller = addPlayer("market_claim_seller", "1000");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            assertEquals(1, listingIds().size(), "the fixture never wrote the listing");
            final String id = listingIds().get(0);
            expireListing(id);
            this.ess.reload();

            assertEquals(1, this.ess.getMarket().expireDue(System.currentTimeMillis()),
                    "the expired listing was not swept into the claim box");
            dispatch(seller, "market claim");
            assertEquals(0, listingIds().size(), "the expired listing is still in market.yml");
            assertEquals(1, countDiamonds(seller), "the claimed item did not reach the seller's inventory");
        } finally {
            Essence.TESTING = true;
        }
    }

    private void expireListing(final String id) {
        final File file = marketFile();
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        final ConfigurationSection listings = config.getConfigurationSection("market.listings");
        assertNotNull(listings, "market.yml holds no market.listings section");
        config.set("market.listings." + id + ".expires-at", 1L);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not rewrite market.yml for the expiry case", ex);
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

    private BigDecimal money(final PlayerMock player) {
        return this.ess.getUser(player).getMoney();
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private File marketFile() {
        return new File(this.ess.getDataFolder(), "market.yml");
    }

    private List<String> listingIds() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(marketFile());
        final ConfigurationSection listings = config.getConfigurationSection("market.listings");
        if (listings == null) {
            return new ArrayList<>();
        }
        return new ArrayList<>(listings.getKeys(false));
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
}
