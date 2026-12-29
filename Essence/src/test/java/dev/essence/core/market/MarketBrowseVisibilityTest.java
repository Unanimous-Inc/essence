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
import org.bukkit.inventory.Inventory;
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
 * Pins who may see the market browse screen: a player without {@code essence.market} gets the refusal line and sees
 * no other player's listing, an owner without the node still sees their own rows, and a player holding the node sees
 * every listing the per-listing permission allows.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MarketBrowseVisibilityTest {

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
            Files.deleteIfExists(marketFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear market.yml for the next case", ex);
        }
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void aPlayerWithoutTheBrowseNodeGetsTheRefusalAndSeesNoOtherPlayersListing() throws Exception {
        final PlayerMock seller = addPlayer("market_vis_seller_one");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        final PlayerMock stranger = addPlayer("market_vis_stranger_one");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            listedId();
            drain(stranger);

            dispatch(stranger, "market browse");

            final String said = drain(stranger);
            assertTrue(said.contains("essence.market"),
                    "a player without the browse node was not told which node opens the market: " + said);
            final Inventory shown = MarketMenu.browse(this.ess, stranger, 0).getInventory();
            assertFalse(shown.contains(Material.DIAMOND),
                    "a player without the browse node was shown another player's market listing");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anOwnerWithoutTheBrowseNodeStillSeesTheirOwnRows() throws Exception {
        final PlayerMock seller = addPlayer("market_vis_owner_one");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        final PermissionAttachment browseNode = granted(seller, "essence.market");
        granted(seller, "essence.market.sell");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            listedId();
            browseNode.setPermission("essence.market", false);
            drain(seller);

            dispatch(seller, "market browse");

            final String said = drain(seller);
            assertTrue(said.contains("essence.market"),
                    "an owner without the browse node was not told which node reveals the rest: " + said);
            final Inventory shown = MarketMenu.browse(this.ess, seller, 0).getInventory();
            assertTrue(shown.contains(Material.DIAMOND),
                    "an owner without the browse node lost sight of their own market listing");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aPlayerWithTheBrowseNodeSeesOtherPlayersListings() throws Exception {
        final PlayerMock seller = addPlayer("market_vis_seller_two");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(seller, "essence.market");
        granted(seller, "essence.market.sell");
        final PlayerMock browser = addPlayer("market_vis_browser_two");
        granted(browser, "essence.market");

        Essence.TESTING = false;
        try {
            dispatch(seller, "market sell 100");
            listedId();
            drain(browser);

            dispatch(browser, "market browse");

            final String said = drain(browser);
            assertFalse(said.contains("essence.market"),
                    "a player holding the browse node was refused the market: " + said);
            final Inventory shown = MarketMenu.browse(this.ess, browser, 0).getInventory();
            assertTrue(shown.contains(Material.DIAMOND),
                    "a player holding the browse node was not shown the market listing");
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

    private PermissionAttachment granted(final PlayerMock player, final String node) {
        final PermissionAttachment attachment = player.addAttachment(this.ess, node, true);
        this.attachments.add(attachment);
        return attachment;
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private String listedId() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(marketFile());
        final ConfigurationSection listings = config.getConfigurationSection("market.listings");
        assertNotNull(listings, "market.yml holds no market.listings section");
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

    private File marketFile() {
        return new File(this.ess.getDataFolder(), "market.yml");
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
