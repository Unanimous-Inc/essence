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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins who may see the auction-house listing: a player without {@code essence.auctionhouse.use} gets the refusal
 * line and sees no other player's listing, an owner without the node still sees their own rows, and a player holding
 * the node sees every listing.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AuctionBrowseVisibilityTest {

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
    public void aPlayerWithoutTheBrowseNodeSeesNoOtherPlayersListingAndGetsTheRefusal() throws Exception {
        final PlayerMock seller = addPlayer("ah_vis_seller_one");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.ah");
        granted(seller, "essence.auctionhouse.sell");
        final PlayerMock stranger = addPlayer("ah_vis_stranger_one");
        granted(stranger, "essence.ah");

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 100");
            final String listing = listedId();
            drain(stranger);

            dispatch(stranger, "ah browse");

            final String said = drain(stranger);
            assertTrue(said.contains("essence.auctionhouse.use"),
                    "a player without the browse node was not told which node opens the listing: " + said);
            assertFalse(said.contains(listing),
                    "a player without the browse node was shown another player's listing: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anOwnerWithoutTheBrowseNodeStillSeesTheirOwnListing() throws Exception {
        final PlayerMock seller = addPlayer("ah_vis_owner_one");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.ah");
        granted(seller, "essence.auctionhouse.sell");

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 100");
            final String listing = listedId();
            drain(seller);

            dispatch(seller, "ah browse");

            final String said = drain(seller);
            assertTrue(said.contains(listing),
                    "an owner without the browse node lost sight of their own listing: " + said);
            assertTrue(said.contains("essence.auctionhouse.use"),
                    "an owner without the browse node was not told which node reveals the rest: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aPlayerWithTheBrowseNodeSeesOtherPlayersListings() throws Exception {
        final PlayerMock seller = addPlayer("ah_vis_seller_two");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.ah");
        granted(seller, "essence.auctionhouse.sell");
        final PlayerMock browser = addPlayer("ah_vis_browser_two");
        granted(browser, "essence.ah");
        granted(browser, "essence.auctionhouse.use");

        Essence.TESTING = false;
        try {
            dispatch(seller, "ah sell 100");
            final String listing = listedId();
            drain(browser);

            dispatch(browser, "ah browse");

            final String said = drain(browser);
            assertTrue(said.contains(listing),
                    "a player holding the browse node was not shown the listing: " + said);
            assertFalse(said.contains("essence.auctionhouse.use"),
                    "a player holding the browse node was refused the listing: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * The documented grant is the sell node alone: the dispatcher checks {@code essence.ah} before the command body
     * runs, so an auction-house grant reaches nothing unless the family node resolves that dispatch node.
     */
    @Test
    public void aSellNodeGrantAloneAdmitsTheAuctionHouseCommand() throws Exception {
        final PlayerMock seller = addPlayer("ah_vis_dispatch_seller");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.auctionhouse.sell");

        Essence.TESTING = false;
        try {
            assertTrue(seller.hasPermission("essence.ah"),
                    "a grant of essence.auctionhouse.sell did not resolve the essence.ah dispatch node");
            dispatch(seller, "ah sell 100");
            final String listing = listedId();
            final String said = drain(seller);
            assertTrue(said.contains(listing),
                    "the sell node holder was refused at /ah dispatch: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock addPlayer(final String name) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        final User user = this.ess.getUser(player);
        user.setMoney(new BigDecimal("1000"));
        return player;
    }

    private void granted(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private String listedId() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(auctionFile());
        final ConfigurationSection listings = config.getConfigurationSection("auction-house.listings");
        assertNotNull(listings, "auction-house.yml holds no auction-house.listings section");
        final List<String> ids = new ArrayList<>(listings.getKeys(false));
        assertEquals(1, ids.size(), "the fixture never listed the item, so this case proves nothing");
        return ids.get(0);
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

    private File auctionFile() {
        return new File(this.ess.getDataFolder(), "auction-house.yml");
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
