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
package dev.essence.core.visibility;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.gui.GuiCommand;
import dev.essence.core.gui.GuiCommandRegistry;
import dev.essence.core.gui.MenuHolder;
import dev.essence.core.market.MarketMenu;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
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
 * Compares the browse and list surfaces of the modules outside PR #902's audit - crates, quests, market, auction
 * house and chest shops - for the same viewer: a row the command refuses must not appear in the command menu, and a
 * gated subcommand or listing must not appear in tab completion.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BrowseGateParityTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("gateworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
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
            player.closeInventory();
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        deleteDataFile("market.yml");
        deleteDataFile("auction-house.yml");
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void cratesPreviewRowAndCrateTabFollowThePreviewNode() {
        final PlayerMock lister = addPlayer("gate_crates_lister", "essence.crates");
        deny(lister, "essence.crates.preview");
        deny(lister, "essence.crates.give");
        final PlayerMock previewer = addPlayer("gate_crates_previewer", "essence.crates",
                "essence.crates.preview");
        final PlayerMock previewOnly = addPlayer("gate_crates_preview_only", "essence.crates.preview");
        deny(previewOnly, "essence.crates");
        final PlayerMock giver = addPlayer("gate_crates_giver", "essence.crates", "essence.crates.give");

        Essence.TESTING = false;
        try {
            final String refused = dispatchForOutput(lister, "crates preview vote");
            assertTrue(refused.contains("essence.crates.preview"),
                    "the preview command did not name its missing node: " + refused);
            assertFalse(menuRows(lister, "crates").contains("crates"),
                    "the command menu offered the /crates preview row to a viewer who lacks essence.crates.preview");
            assertTrue(menuRows(previewer, "crates").contains("crates"),
                    "the command menu hid the /crates preview row from a holder of essence.crates.preview");
            assertFalse(menuRows(previewOnly, "crates").contains("crates"),
                    "the command menu offered the /crates preview row to a viewer whose /crates dispatch is denied");

            final List<String> deniedCrates = completions(lister, "crates", "preview");
            assertFalse(deniedCrates.contains("vote"),
                    "tab completion offered crate names to a viewer who lacks essence.crates.preview: " + deniedCrates);
            final List<String> permittedCrates = completions(previewer, "crates", "preview");
            assertTrue(permittedCrates.contains("vote"),
                    "tab completion hid crate names from a holder of essence.crates.preview: " + permittedCrates);

            final List<String> deniedPlayers = completions(lister, "crates", "give");
            assertFalse(deniedPlayers.contains("gate_crates_previewer"),
                    "tab completion offered player names to a viewer who lacks essence.crates.give: " + deniedPlayers);
            final List<String> permittedPlayers = completions(giver, "crates", "give");
            assertTrue(permittedPlayers.contains("gate_crates_previewer"),
                    "tab completion hid player names from a holder of essence.crates.give: " + permittedPlayers);

            final String listed = dispatchForOutput(lister, "crates");
            assertTrue(listed.contains("vote"),
                    "the /crates list hid crates from a holder of essence.crates: " + listed);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void marketTabAndBrowseScreenFollowTheMarketNodes() throws Exception {
        final PlayerMock seller = addPlayer("gate_market_seller", "essence.market", "essence.market.sell",
                "essence.market.use");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        final PlayerMock viewer = addPlayer("gate_market_viewer", "essence.market");
        final PlayerMock outsider = addPlayer("gate_market_outsider");
        final PlayerMock browser = addPlayer("gate_market_browser", "essence.market", "essence.market.use");
        this.ess.getUser(browser).setMoney(new BigDecimal("1000"));

        Essence.TESTING = false;
        try {
            dispatchForOutput(seller, "market sell 100");
            final String id = singleId("market.yml", "market.listings");

            final String refused = dispatchForOutput(viewer, "market sell 100");
            assertTrue(refused.contains("essence.market.sell"),
                    "the market sell command did not name its missing node: " + refused);
            final List<String> denied = completions(viewer, "market");
            assertTrue(denied.contains("browse"),
                    "tab completion hid /market browse from a holder of essence.market: " + denied);
            assertFalse(denied.contains("sell"),
                    "tab completion offered /market sell without essence.market.sell: " + denied);
            assertFalse(denied.contains("buy"),
                    "tab completion offered /market buy without essence.market.use: " + denied);
            assertTrue(denied.contains("cancel") && denied.contains("claim") && denied.contains("mine")
                            && denied.contains("permission"),
                    "tab completion hid the market actions essence.market admits: " + denied);
            assertFalse(denied.contains("reload"),
                    "tab completion offered /market reload without essence.market.admin: " + denied);

            final Inventory hidden = MarketMenu.browse(this.ess, outsider, 0).getInventory();
            assertFalse(hidden.contains(Material.DIAMOND),
                    "the market screen showed another player's listing to a viewer without essence.market");
            assertTrue(menuRows(viewer, "market").contains("market"),
                    "the command menu hid the /market browse row from a holder of essence.market");

            final Inventory visible = MarketMenu.browse(this.ess, viewer, 0).getInventory();
            assertTrue(visible.contains(Material.DIAMOND),
                    "the market screen hid the listing from a holder of essence.market");
            final List<String> permitted = completions(browser, "market");
            assertTrue(permitted.contains("buy") && permitted.contains("claim"),
                    "tab completion hid the use actions from a holder of essence.market.use: " + permitted);

            dispatchForOutput(seller, "market permission " + id + " gate.market.secret");
            final List<String> hiddenIds = completions(browser, "market", "buy");
            assertFalse(hiddenIds.contains(id),
                    "tab completion offered a listing the viewer holds no permission to see: " + hiddenIds);
            final String missing = dispatchForOutput(browser, "market buy " + id);
            assertTrue(missing.contains("There is no market listing") && missing.contains(id),
                    "the buy command did not refuse the hidden listing as missing: " + missing);

            grant(browser, "gate.market.secret");
            final List<String> visibleIds = completions(browser, "market", "buy");
            assertTrue(visibleIds.contains(id),
                    "tab completion hid a listing after the viewer was granted its node: " + visibleIds);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void auctionTabAndBrowseRowFollowTheAuctionNodes() {
        final PlayerMock seller = addPlayer("gate_ah_seller", "essence.auctionhouse.sell");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        final PlayerMock browser = addPlayer("gate_ah_browser", "essence.auctionhouse.use");

        Essence.TESTING = false;
        try {
            dispatchForOutput(seller, "ah sell 100");
            final String id = singleId("auction-house.yml", "auction-house.listings");

            final String refused = dispatchForOutput(seller, "ah buy " + id);
            assertTrue(refused.contains("essence.auctionhouse.use"),
                    "the buy command did not name its missing node: " + refused);
            final List<String> denied = completions(seller, "ah");
            assertTrue(denied.contains("sell"),
                    "tab completion hid /ah sell from a holder of essence.auctionhouse.sell: " + denied);
            assertTrue(denied.contains("browse"),
                    "tab completion hid /ah browse from a holder of essence.auctionhouse.sell: " + denied);
            assertTrue(denied.contains("info"),
                    "tab completion hid /ah info from a holder of essence.auctionhouse.sell: " + denied);
            assertFalse(denied.contains("buy"),
                    "tab completion offered /ah buy without essence.auctionhouse.use: " + denied);
            assertFalse(denied.contains("cancel"),
                    "tab completion offered /ah cancel without essence.auctionhouse.use: " + denied);
            assertFalse(denied.contains("claim"),
                    "tab completion offered /ah claim without essence.auctionhouse.use: " + denied);
            assertFalse(denied.contains("reload"),
                    "tab completion offered /ah reload without essence.auctionhouse.admin: " + denied);
            final List<String> deniedIds = completions(seller, "ah", "buy");
            assertFalse(deniedIds.contains(id),
                    "tab completion offered a listing id for a subcommand the viewer may not run: " + deniedIds);
            assertTrue(completions(seller, "ah", "info").contains(id),
                    "tab completion hid the viewer's own listing from /ah info");

            assertFalse(menuRows(seller, "ah browse").contains("ah browse"),
                    "the command menu offered the /ah browse row to a viewer without essence.auctionhouse.use");
            assertTrue(menuRows(browser, "ah browse").contains("ah browse"),
                    "the command menu hid the /ah browse row from a holder of essence.auctionhouse.use");

            final List<String> permitted = completions(browser, "ah");
            assertTrue(permitted.contains("buy") && permitted.contains("cancel") && permitted.contains("claim"),
                    "tab completion hid the use actions from a holder of essence.auctionhouse.use: " + permitted);
            assertFalse(permitted.contains("sell"),
                    "tab completion offered /ah sell without essence.auctionhouse.sell: " + permitted);
            final List<String> visibleIds = completions(browser, "ah", "buy");
            assertTrue(visibleIds.contains(id),
                    "tab completion hid a listing id from a holder of essence.auctionhouse.use: " + visibleIds);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void chestShopTabAndListRowFollowTheChestShopNodes() {
        final PlayerMock viewer = addPlayer("gate_shop_viewer", "essence.chestshop");
        final PlayerMock creator = addPlayer("gate_shop_creator", "essence.chestshops.create");
        final PlayerMock admin = addPlayer("gate_shop_admin", "essence.chestshops.admin");

        Essence.TESTING = false;
        try {
            final String refused = dispatchForOutput(viewer, "chestshop create 100");
            assertTrue(refused.contains("essence.chestshops.create"),
                    "the create command did not name its missing node: " + refused);
            final List<String> denied = completions(viewer, "chestshop");
            assertTrue(denied.contains("list") && denied.contains("info") && denied.contains("remove"),
                    "tab completion hid the actions a base holder may run: " + denied);
            assertFalse(denied.contains("create"),
                    "tab completion offered /chestshop create without essence.chestshops.create: " + denied);
            assertFalse(denied.contains("reload"),
                    "tab completion offered /chestshop reload without essence.chestshops.admin: " + denied);

            assertTrue(completions(creator, "chestshop").contains("create"),
                    "tab completion hid /chestshop create from a holder of essence.chestshops.create");
            assertFalse(completions(creator, "chestshop").contains("reload"),
                    "tab completion offered /chestshop reload to a create holder without the admin node");
            assertTrue(completions(admin, "chestshop").contains("reload"),
                    "tab completion hid /chestshop reload from a holder of essence.chestshops.admin");

            assertFalse(menuRows(viewer, "chestshop list").contains("chestshop list"),
                    "the command menu offered the /chestshop list row without essence.chestshops.use");
            final PlayerMock user = addPlayer("gate_shop_user", "essence.chestshops.use");
            assertTrue(menuRows(user, "chestshop list").contains("chestshop list"),
                    "the command menu hid the /chestshop list row from a holder of essence.chestshops.use");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void questsMenuRowTabAndProgressScreenFollowTheQuestsNode() {
        final PlayerMock outsider = addPlayer("gate_quest_out");
        final PlayerMock holder = addPlayer("gate_quest_holder", "essence.quests");
        final PlayerMock staff = addPlayer("gate_quest_staff", "essence.quests", "essence.quests.reset",
                "essence.quests.others");
        final PlayerMock achiever = addPlayer("gate_achiever", "essence.achievements");

        Essence.TESTING = false;
        try {
            this.ess.getMenus().openMain(outsider);
            assertFalse(openedMenu(outsider).getEntries().contains("quests"),
                    "the main menu offered the quests row without essence.quests");
            outsider.closeInventory();
            this.ess.getMenus().openMain(holder);
            assertTrue(openedMenu(holder).getEntries().contains("quests"),
                    "the main menu hid the quests row from a holder of essence.quests");
            holder.closeInventory();

            final String refused = dispatchForOutput(outsider, "quests");
            assertTrue(refused.contains("essence.quests"),
                    "the quests command did not name its missing node: " + refused);
            assertFalse(isMenuOpen(outsider), "the quests command opened the progress screen without essence.quests");
            this.ess.getMenus().openQuests(holder);
            assertTrue(openedMenu(holder).getEntries().contains("mine-stone"),
                    "the quests progress screen did not list the shipped quests");
            holder.closeInventory();

            final List<String> denied = completions(holder, "quests");
            assertFalse(denied.contains("reset"),
                    "tab completion offered /quests reset without essence.quests.reset: " + denied);
            assertFalse(denied.contains("gate_quest_out"),
                    "tab completion offered player names without essence.quests.others: " + denied);
            final List<String> permitted = completions(staff, "quests");
            assertTrue(permitted.contains("reset"),
                    "tab completion hid /quests reset from a holder of essence.quests.reset: " + permitted);
            assertTrue(permitted.contains("gate_quest_holder"),
                    "tab completion hid player names from a holder of essence.quests.others: " + permitted);

            assertTrue(menuRows(achiever, "achievements").contains("achievements"),
                    "the command menu hid the achievements row from a holder of essence.achievements");
            assertFalse(menuRows(holder, "achievements").contains("achievements"),
                    "the command menu offered the achievements row without essence.achievements");
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock addPlayer(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player);
        for (final String node : nodes) {
            grant(player, node);
        }
        return player;
    }

    private void grant(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    private void deny(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, false));
    }

    private List<String> menuRows(final PlayerMock player, final String commandId) {
        final GuiCommand entry = GuiCommandRegistry.get(commandId);
        assertNotNull(entry, "the command menu no longer offers " + commandId);
        player.closeInventory();
        this.ess.getMenus().openCategory(player, entry.getCategory());
        final List<String> rows = new ArrayList<>(openedMenu(player).getEntries());
        player.closeInventory();
        return rows;
    }

    private List<String> completions(final PlayerMock player, final String commandName, final String... args) {
        final User user = this.ess.getUser(player);
        final EssenceCommand command = command(commandName);
        final String[] full = new String[args.length + 1];
        System.arraycopy(args, 0, full, 0, args.length);
        full[args.length] = "";
        return command.tabComplete(this.server, user, commandName, null, full);
    }

    private EssenceCommand command(final String name) {
        try {
            final Class<?> type = Class.forName(EssenceCommand.class.getPackage().getName() + ".Command" + name);
            final EssenceCommand command = (EssenceCommand) type.getDeclaredConstructor().newInstance();
            command.setEssence(this.ess);
            return command;
        } catch (final ReflectiveOperationException ex) {
            throw new IllegalStateException("no command class for /" + name, ex);
        }
    }

    private String dispatchForOutput(final PlayerMock player, final String command) {
        drain(player);
        this.server.dispatchCommand(player, command);
        return drain(player);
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

    private MenuHolder openedMenu(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Object holder = view.getTopInventory() == null ? null : view.getTopInventory().getHolder();
        assertTrue(holder instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) holder;
    }

    private boolean isMenuOpen(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        return view != null && view.getTopInventory() != null
                && view.getTopInventory().getHolder() instanceof MenuHolder;
    }

    private String singleId(final String fileName, final String sectionPath) {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(new File(this.ess.getDataFolder(),
                fileName));
        final ConfigurationSection section = config.getConfigurationSection(sectionPath);
        assertNotNull(section, fileName + " holds no " + sectionPath + " section");
        final List<String> ids = new ArrayList<>(section.getKeys(false));
        assertEquals(1, ids.size(), "the fixture did not create exactly one row in " + sectionPath);
        return ids.get(0);
    }

    private void deleteDataFile(final String name) {
        final File file = new File(this.ess.getDataFolder(), name);
        file.delete();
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
