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
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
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
 * Pins who sees what in {@code /chestshop list}: a player without {@code essence.chestshops.use} gets the refusal line
 * and sees no other player's shop, an owner without the node still sees their own rows, and a player holding the node
 * sees every shop.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ChestShopListVisibilityTest {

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
        this.world = this.server.addSimpleWorld("shoplistworld");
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
    public void aPlayerWithoutTheBrowseNodeSeesAnEmptyListAndGetsTheRefusal() throws Exception {
        final PlayerMock owner = addPlayer("shoplist_owner_one");
        final PlayerMock stranger = addPlayer("shoplist_stranger_one");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(stranger, "essence.chestshop");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            final String shop = listedId();
            drain(stranger);

            dispatch(stranger, "chestshop list");

            final String said = drain(stranger);
            assertTrue(said.contains("essence.chestshops.use"),
                    "a player without the browse node was not told which node opens the shop list: " + said);
            assertFalse(said.contains(shop),
                    "a player without the browse node was shown another player's chest shop: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anOwnerWithoutTheBrowseNodeStillSeesTheirOwnShop() throws Exception {
        final PlayerMock owner = addPlayer("shoplist_owner_two");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            final String shop = listedId();
            drain(owner);

            dispatch(owner, "chestshop list");

            final String said = drain(owner);
            assertTrue(said.contains(shop),
                    "an owner without the browse node lost sight of their own chest shop: " + said);
            assertTrue(said.contains("essence.chestshops.use"),
                    "an owner without the browse node was not told which node reveals the rest: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aPlayerWithTheBrowseNodeSeesTheShop() throws Exception {
        final PlayerMock owner = addPlayer("shoplist_owner_three");
        final PlayerMock browser = addPlayer("shoplist_browser_three");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshop");
        granted(owner, "essence.chestshops.create");
        granted(browser, "essence.chestshop");
        granted(browser, "essence.chestshops.use");
        placeChest();

        Essence.TESTING = false;
        try {
            dispatch(owner, "chestshop create 100");
            final String shop = listedId();
            drain(browser);

            dispatch(browser, "chestshop list");

            final String said = drain(browser);
            assertTrue(said.contains(shop),
                    "a player holding the browse node was not shown the chest shop: " + said);
            assertFalse(said.contains("essence.chestshops.use"),
                    "a player holding the browse node was refused the list: " + said);
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * The documented grant is the create node alone: the dispatcher checks {@code essence.chestshop} before the
     * command body runs, so a chest-shops grant reaches nothing unless the family node resolves that dispatch node.
     */
    @Test
    public void aCreateNodeGrantAloneAdmitsTheChestshopCommand() throws Exception {
        final PlayerMock owner = addPlayer("shoplist_dispatch_owner");
        faceChest(owner);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        granted(owner, "essence.chestshops.create");
        placeChest();

        Essence.TESTING = false;
        try {
            assertTrue(owner.hasPermission("essence.chestshop"),
                    "a grant of essence.chestshops.create did not resolve the essence.chestshop dispatch node");
            dispatch(owner, "chestshop create 100");
            final String shop = listedId();
            final String said = drain(owner);
            assertTrue(said.contains(shop),
                    "the create node holder was refused at /chestshop dispatch: " + said);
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

    private void faceChest(final PlayerMock player) {
        player.teleport(new Location(this.world, 9.5D, 64.0D, 10.5D, -90.0F, 45.0F));
    }

    private void placeChest() {
        this.world.getBlockAt(10, 64, 10).setType(Material.CHEST);
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private String listedId() {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(shopsFile());
        final ConfigurationSection shops = config.getConfigurationSection("chest-shops.shops");
        assertNotNull(shops, "chest-shops.yml holds no chest-shops.shops section");
        final List<String> ids = new ArrayList<>(shops.getKeys(false));
        assertEquals(1, ids.size(), "the fixture never created a shop, so this case proves nothing");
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

    private File shopsFile() {
        return new File(this.ess.getDataFolder(), "chest-shops.yml");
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
