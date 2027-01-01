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

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.gui.GuiCommandRegistry;
import dev.essence.core.gui.MenuHolder;
import dev.essence.core.market.MarketMenu;
import dev.essence.core.punishments.PunishmentEntry;
import dev.essence.core.punishments.PunishmentMenu;
import dev.essence.core.punishments.PunishmentType;
import dev.essence.core.tickets.Tickets;
import dev.essence.core.warps.WarpCategories;
import org.bukkit.Location;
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
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audits the list and inspect paths of the modules that already carry per-status or per-permission gates:
 * punishments, listings (auction house, player market, chest shops), mail, tickets, homes, warps and spawners.
 *
 * <p>Each case drives the same read as a viewer holding the family node and as a viewer without it, and asserts
 * the gated row is hidden in the command output and the GUI screen alike. A row the family says the viewer may not
 * see must not leak through one surface while the other hides it.</p>
 *
 * <p>One plugin load for the class. {@code Essence.TESTING} is cleared for the bodies, because permissions always
 * answer false while it is set, and restored in the teardown; the module stores are cleared after each case.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PerPermissionVisibilityAuditTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private World farWorld;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.world = this.server.addSimpleWorld("auditworld");
        this.farWorld = this.server.addSimpleWorld("farworld");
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
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        deleteDataFile("punishments.yml");
        deleteDataFile("tickets.yml");
        deleteDataFile("auction-house.yml");
        deleteDataFile("market.yml");
        deleteDataFile("chest-shops.yml");
        clearWarps();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void punishmentHistoryAndScreenHideRowsOutsideTheViewersStatusNodes() throws Exception {
        final PlayerMock staff = addPlayer("audit_punish_staff", "essence.punishments",
                "essence.punishments.view.expired", "essence.punishments.view.others");
        final PlayerMock target = addPlayer("audit_punish_target");
        final long now = System.currentTimeMillis();
        final User targetUser = this.ess.getUser(target);
        this.ess.getPunishments().record(PunishmentType.BAN, staff.getUniqueId(), staff.getName(),
                targetUser.getUUID(), targetUser.getName(), "audit-permanent-row", 0L);
        this.ess.getPunishments().record(PunishmentType.TEMP_BAN, staff.getUniqueId(), staff.getName(),
                targetUser.getUUID(), targetUser.getName(), "audit-expired-row", now - 60000L);

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(staff, "punishments " + target.getName());
            assertTrue(out.contains("audit-expired-row"),
                    "the expired row the viewer holds the node for was not listed: " + out);
            assertFalse(out.contains("audit-permanent-row"),
                    "the command listed a permanent row the viewer holds no view node for: " + out);

            this.ess.getMenus().open(staff, MenuHolder.Type.COMMANDS, 0, null, GuiCommandRegistry.ECONOMY,
                    MenuHolder.Type.CATEGORIES);
            final List<String> entries = openedMenu(staff).getEntries();
            assertTrue(entries.contains("punishments menu"),
                    "the economy menu hid the punishments row from a holder of essence.punishments.view.expired: "
                            + entries);

            this.server.dispatchCommand(staff, "punishments menu " + target.getName());
            final PunishmentMenu menu = openHolder(staff, PunishmentMenu.class);
            assertNotNull(menu, "the history screen did not open for a holder of essence.punishments.view.expired");
            boolean expiredShown = false;
            boolean permanentShown = false;
            for (final PunishmentEntry entry : menu.getEntries()) {
                expiredShown = expiredShown || "audit-expired-row".equals(entry.getReason());
                permanentShown = permanentShown || "audit-permanent-row".equals(entry.getReason());
            }
            assertTrue(expiredShown, "the history screen hid the expired row the viewer may read");
            assertFalse(permanentShown, "the history screen listed the permanent row the viewer may not read");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void ticketQueueAndScreenHideStatusesTheStaffMemberCannotView() throws Exception {
        final PlayerMock creator = addPlayer("audit_ticket_creator");
        final PlayerMock staff = addPlayer("audit_ticket_staff", "essence.ticket", "essence.tickets.view.open");
        final Tickets.Ticket open = this.ess.getTickets().submit(creator.getUniqueId(), creator.getName(),
                "audit-open-ticket");
        final Tickets.Ticket closed = this.ess.getTickets().submit(creator.getUniqueId(), creator.getName(),
                "audit-closed-ticket");
        this.ess.getTickets().close(closed.getId(), "admin");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(staff, "ticket list");
            assertTrue(out.contains("audit-open-ticket"), "the open ticket was not listed: " + out);
            assertFalse(out.contains("audit-closed-ticket"),
                    "the command listed the closed ticket without the view.closed node: " + out);

            this.ess.getMenus().open(staff, MenuHolder.Type.TICKETS, 0);
            final List<String> rows = openedMenu(staff).getEntries();
            assertTrue(rows.contains(String.valueOf(open.getId())),
                    "the queue screen did not list the open ticket: " + rows);
            assertFalse(rows.contains(String.valueOf(closed.getId())),
                    "the queue screen listed the closed ticket without the view.closed node: " + rows);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void mailInboxIsHiddenFromAViewerWithoutTheMailNode() throws Exception {
        final PlayerMock viewer = addPlayer("audit_mail_viewer");
        this.attachments.add(viewer.addAttachment(this.ess, "essence.mail", false));
        final PlayerMock holder = addPlayer("audit_mail_holder", "essence.mail");
        final ArrayList<MailMessage> messages = new ArrayList<>();
        messages.add(new MailMessage(false, false, "Console", null, System.currentTimeMillis(), 0L,
                "audit-mail-body"));
        this.ess.getUser(viewer).setMailList(messages);
        final ArrayList<MailMessage> holderInbox = new ArrayList<>();
        holderInbox.add(new MailMessage(false, false, "Console", null, System.currentTimeMillis(), 0L,
                "audit-mail-body"));
        this.ess.getUser(holder).setMailList(holderInbox);

        Essence.TESTING = false;
        try {
            final String denied = dispatchForOutput(viewer, "mail read");
            assertFalse(denied.contains("audit-mail-body"),
                    "a player without essence.mail was shown their inbox by the command: " + denied);
            assertTrue(denied.contains("essence.mail"),
                    "a player without essence.mail was not told which node opens the inbox: " + denied);

            this.ess.getMenus().open(viewer, MenuHolder.Type.MAIL, 0);
            assertFalse(isMenuOpen(viewer), "a player without essence.mail was given the mail screen");

            final String shown = dispatchForOutput(holder, "mail read");
            assertTrue(shown.contains("audit-mail-body"),
                    "a player holding essence.mail did not see their inbox: " + shown);
            this.ess.getMenus().open(holder, MenuHolder.Type.MAIL, 0);
            assertEquals(1, openedMenu(holder).getEntries().size(),
                    "a player holding essence.mail was not given their inbox row");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void homesListAndScreenHideAHomeInAnUnauthorizedWorld() throws Exception {
        final PlayerMock viewer = addPlayer("audit_home_viewer", "essence.home");
        viewer.teleport(new Location(this.world, 0, 64, 0));
        final User user = this.ess.getUser(viewer);
        user.setHome("here", new Location(this.world, 3, 64, 3));
        user.setHome("far", new Location(this.farWorld, 5, 64, 5));
        setWorldHomePermissions(true);

        Essence.TESTING = false;
        try {
            final String out = dispatchHomeListing(viewer);
            assertTrue(out.contains("here"), "the home in the authorized world was not listed: " + out);
            assertFalse(out.contains("far"),
                    "the command listed a home in a world the viewer holds no essence.worlds node for: " + out);

            this.ess.getMenus().open(viewer, MenuHolder.Type.HOMES, 0);
            final List<String> rows = openedMenu(viewer).getEntries();
            assertTrue(rows.contains("here"), "the homes screen hid the authorized home: " + rows);
            assertFalse(rows.contains("far"),
                    "the homes screen listed a home in a world the viewer holds no node for: " + rows);

            grant(viewer, "essence.worlds.farworld");
            final String now = dispatchHomeListing(viewer);
            assertTrue(now.contains("far"),
                    "the home stayed hidden after the viewer was granted its world node: " + now);
        } finally {
            Essence.TESTING = true;
            setWorldHomePermissions(false);
        }
    }

    @Test
    public void warpListsMenuAndInspectHideAStatedPermissionWarp() throws Exception {
        this.ess.getWarps().setWarp("openwarp", new Location(this.world, 1, 64, 1));
        this.ess.getWarps().setWarp("secretwarp", new Location(this.world, 2, 64, 2));
        assertTrue(this.ess.getWarps().setWarpPermission("secretwarp", "essence.warps.stated"),
                "the fixture could not write the warp's stated permission");

        final PlayerMock viewer = addPlayer("audit_warp_viewer", "essence.warps", "essence.warp",
                "essence.warpinfo");
        final PlayerMock holder = addPlayer("audit_warp_holder", "essence.warps", "essence.warp",
                "essence.warps.stated");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(viewer, "warps list");
            assertTrue(out.contains("openwarp"), "the open warp was not listed: " + out);
            assertFalse(out.contains("secretwarp"),
                    "the command listed a warp whose stated permission the viewer lacks: " + out);

            assertFalse(new WarpCategories(this.ess).visible(this.ess.getUser(viewer)).get("default")
                    .contains("secretwarp"),
                    "the warp category menu listed a warp whose stated permission the viewer lacks");

            this.ess.getMenus().open(viewer, MenuHolder.Type.WARPS, 0);
            final List<String> rows = openedMenu(viewer).getEntries();
            assertTrue(rows.contains("openwarp"), "the warps screen hid the open warp: " + rows);
            assertFalse(rows.contains("secretwarp"),
                    "the warps screen listed a warp whose stated permission the viewer lacks: " + rows);

            final String info = dispatchForOutput(viewer, "warps info secretwarp");
            assertFalse(info.contains("essence.warps.stated"),
                    "the command printed the details of a warp the viewer may not use: " + info);
            final String warpInfo = dispatchForOutput(viewer, "warpinfo secretwarp");
            assertFalse(warpInfo.contains("Information for warp"),
                    "the inspect command printed the location of a warp the viewer may not use: " + warpInfo);

            final String held = dispatchForOutput(holder, "warps list");
            assertTrue(held.contains("secretwarp"),
                    "a holder of the stated permission node was not shown the warp: " + held);
            assertTrue(new WarpCategories(this.ess).visible(this.ess.getUser(holder)).get("default")
                    .contains("secretwarp"), "the warp category menu hid the warp from a holder of its stated node");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void spawnerMobListOffersOnlyMobsTheViewerMayPlace() throws Exception {
        final PlayerMock viewer = addPlayer("audit_spawner_viewer", "essence.spawner",
                "essence.spawner.creeper");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(viewer, "spawner");
            assertTrue(out.contains("creeper"), "the permitted mob was not offered: " + out);
            assertFalse(out.contains("zombie"),
                    "the mob list offered a mob the viewer holds no essence.spawner node for: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void auctionInspectAndMarketScreenHideListingsBeyondTheBrowseNode() throws Exception {
        final PlayerMock seller = addPlayer("audit_listing_seller", "essence.ah", "essence.auctionhouse.sell",
                "essence.market", "essence.market.sell");
        seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
        final PlayerMock viewer = addPlayer("audit_listing_viewer", "essence.ah");
        final PlayerMock browser = addPlayer("audit_listing_browser", "essence.ah", "essence.auctionhouse.use",
                "essence.market");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(seller, "ah sell 100");
            final String auctionId = singleId("auction-house.yml", "auction-house.listings");
            drain(viewer);

            final String info = dispatchForOutput(viewer, "ah info " + auctionId);
            assertFalse(info.contains(auctionId) && info.contains("audit_listing_seller"),
                    "the inspect command printed a listing the viewer holds no browse node for: " + info);
            final String browse = dispatchForOutput(viewer, "ah browse");
            assertFalse(browse.contains(auctionId),
                    "the browse command listed a listing the viewer holds no browse node for: " + browse);
            final String holderInfo = dispatchForOutput(browser, "ah info " + auctionId);
            assertTrue(holderInfo.contains(auctionId) && holderInfo.contains("audit_listing_seller"),
                    "a holder of the browse node could not inspect the listing: " + holderInfo);

            seller.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));
            this.server.dispatchCommand(seller, "market sell 100");
            final String marketId = singleId("market.yml", "market.listings");
            final Inventory hidden = MarketMenu.browse(this.ess, viewer, 0).getInventory();
            assertFalse(hidden.contains(Material.DIAMOND),
                    "the market screen showed a listing to a viewer without essence.market");
            final Inventory shown = MarketMenu.browse(this.ess, browser, 0).getInventory();
            assertTrue(shown.contains(Material.DIAMOND),
                    "the market screen hid the listing from a holder of essence.market");
            final String marketOut = dispatchForOutput(viewer, "market browse");
            assertFalse(marketOut.contains(marketId),
                    "the market command answered a viewer without essence.market with a listing: " + marketOut);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void chestShopInspectHidesAShopBeyondTheBrowseNode() throws Exception {
        final PlayerMock owner = addPlayer("audit_shop_owner", "essence.chestshop", "essence.chestshops.create");
        final PlayerMock viewer = addPlayer("audit_shop_viewer", "essence.chestshop");
        this.world.getBlockAt(10, 64, 10).setType(Material.CHEST);
        faceChest(owner);
        faceChest(viewer);
        owner.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(owner, "chestshop create 100");
            final String shopId = singleId("chest-shops.yml", "chest-shops.shops");
            drain(viewer);

            final String info = dispatchForOutput(viewer, "chestshop info");
            assertFalse(info.contains("audit_shop_owner"),
                    "the inspect command printed a shop the viewer holds no browse node for: " + info);
            assertTrue(info.contains("essence.chestshops.use"),
                    "the inspect command did not tell the viewer which node opens the shop: " + info);
            final String list = dispatchForOutput(viewer, "chestshop list");
            assertFalse(list.contains(shopId),
                    "the list command showed a shop the viewer holds no browse node for: " + list);

            grant(viewer, "essence.chestshops.use");
            final String permitted = dispatchForOutput(viewer, "chestshop info");
            assertTrue(permitted.contains("audit_shop_owner"),
                    "a holder of the browse node could not inspect the shop: " + permitted);
        } finally {
            Essence.TESTING = true;
            this.world.getBlockAt(10, 64, 10).setType(Material.AIR);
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

    private void faceChest(final PlayerMock player) {
        player.teleport(new Location(this.world, 9.5D, 64.0D, 10.5D, -90.0F, 45.0F));
    }

    private String dispatchForOutput(final PlayerMock player, final String command) {
        drain(player);
        this.server.dispatchCommand(player, command);
        return drain(player);
    }

    private String dispatchHomeListing(final PlayerMock player) throws InterruptedException {
        drain(player);
        this.server.dispatchCommand(player, "home");
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            final String message = player.nextMessage();
            if (message != null && message.contains("Homes")) {
                return message;
            }
            Thread.sleep(10L);
        }
        throw new AssertionError("/home sent no homes listing within five seconds");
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

    private <T> T openHolder(final PlayerMock player, final Class<T> type) {
        final InventoryView view = player.getOpenInventory();
        if (view == null || view.getTopInventory() == null) {
            return null;
        }
        final Object holder = view.getTopInventory().getHolder();
        return type.isInstance(holder) ? type.cast(holder) : null;
    }

    private MenuHolder openedMenu(final PlayerMock player) {
        final MenuHolder holder = openHolder(player, MenuHolder.class);
        assertNotNull(holder, "expected an Essence menu for " + player.getName());
        return holder;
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

    private void setWorldHomePermissions(final boolean value) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("world-home-permissions", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field", ex);
        }
    }

    private void deleteDataFile(final String name) {
        final File file = new File(this.ess.getDataFolder(), name);
        if (file.isDirectory()) {
            final File[] children = file.listFiles();
            if (children != null) {
                for (final File child : children) {
                    child.delete();
                }
            }
        }
        file.delete();
    }

    private void clearWarps() {
        deleteDataFile("warps");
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
