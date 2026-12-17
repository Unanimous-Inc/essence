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
package dev.essence.core.gui;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.ChatColor;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.permissions.PermissionDefault;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the read-only permissions page: what it lists, what it says about an account that is not online, and that
 * it refuses a viewer without its node in the words the command layer uses.
 *
 * <p>The page has no command behind it, so its refusal is compared with the line the command layer renders for a
 * missing node rather than with a command that shares the node: the real {@code /world settings} dispatch for a
 * viewer who lacks that node produces that line, and only the node name is substituted. What the word, the colour
 * codes and the {@code Error:} prefix look like is then the command layer's answer, not this test's.</p>
 *
 * <p>Nodes are attached rather than opted into: an op also holds every {@code default: op} node, which would let a
 * listing assertion pass for the wrong reason. {@code Essence.TESTING} is cleared after the load because
 * {@code User.isAuthorized} answers false for every node while it is set.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PermissionMenuTest {

    private static final String NODE = "essence.gui.permissions";
    /** A node no shipped file declares, so it can be registered with a default and removed again. */
    private static final String DEFAULT_NODE = "essence.test.default-node";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("permWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A TESTING load skips the metrics wrapper, and every menu open counts through it. */
    private void stubMetrics() {
        final MetricsWrapper metrics = Mockito.mock(MetricsWrapper.class);
        Mockito.when(metrics.getRegistry()).thenReturn(new MetricsRegistry());
        try {
            final Field field = Essence.class.getDeclaredField("metrics");
            field.setAccessible(true);
            field.set(this.ess, metrics);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer holds its metrics wrapper in a metrics field", ex);
        }
    }

    @Test
    public void thePlayerPageOffersThePermissionsEntryOnlyWithItsNode() {
        final PlayerMock viewer = this.player("PermViewer");
        final PlayerMock target = this.player("PermTarget");

        this.menus.openPlayerDetail(viewer, target.getName(), MenuHolder.Type.PLAYERS);
        assertFalse(this.holder(viewer).getEntries().contains("permissions"),
                "the entry waits for essence.gui.permissions");

        viewer.addAttachment(this.ess, NODE, true);
        this.menus.openPlayerDetail(viewer, target.getName(), MenuHolder.Type.PLAYERS);
        assertTrue(this.holder(viewer).getEntries().contains("permissions"),
                "the entry appears once the node is held");
    }

    @Test
    public void thePageListsEveryEssenceNodeThePlayerHolds() {
        final PlayerMock viewer = this.player("PermViewer");
        viewer.addAttachment(this.ess, NODE, true);
        final PlayerMock target = this.player("PermTarget");
        final PermissionAttachment home = target.addAttachment(this.ess, "essence.home", true);
        final PermissionAttachment warp = target.addAttachment(this.ess, "essence.warp", true);

        this.menus.openPlayerPermissions(viewer, target.getName());

        final MenuHolder page = this.holder(viewer);
        final List<String> entries = page.getEntries();
        assertEquals(MenuHolder.Type.PERMISSIONS, page.getType());
        assertEquals(target.getName(), page.getTarget(), "the page is about the player it was opened for");
        assertTrue(entries.contains("essence.home"), "a granted node is listed: " + entries);
        assertTrue(entries.contains("essence.warp"), "every granted node is listed: " + entries);
        assertFalse(entries.contains("essence.fly"), "a node the player does not hold is not listed: " + entries);
        assertEquals(this.heldEssenceNodes(target), entries,
                "the page is exactly the essence.* nodes the server reports, sorted");
        home.remove();
        warp.remove();
    }

    @Test
    public void aNodeHeldByADefaultIsListedAsHeldTheSameWay() {
        final PlayerMock viewer = this.player("PermViewer");
        viewer.addAttachment(this.ess, NODE, true);
        final PlayerMock target = this.player("PermTarget");
        final PermissionAttachment granted = target.addAttachment(this.ess, "essence.home", true);
        final Permission byDefault = new Permission(DEFAULT_NODE, PermissionDefault.TRUE);
        this.server.getPluginManager().addPermission(byDefault);
        target.recalculatePermissions();

        try {
            this.menus.openPlayerPermissions(viewer, target.getName());

            final MenuHolder page = this.holder(viewer);
            assertTrue(page.getEntries().contains(DEFAULT_NODE),
                    "a node the server reports from a default is held, so it is listed: " + page.getEntries());
            assertEquals(this.hintWith("permissions-source-default"), this.lore(page, DEFAULT_NODE),
                    "a node from a default says so");
            assertEquals(this.hintWith("permissions-source-attachment"), this.lore(page, "essence.home"),
                    "and a node from an attachment says something else");
        } finally {
            this.server.getPluginManager().removePermission(byDefault);
            granted.remove();
            target.recalculatePermissions();
        }
    }

    @Test
    public void anAccountThatIsNotOnlineIsSaidToBeOfflineNotEmpty() {
        final PlayerMock viewer = this.player("PermViewer");
        viewer.addAttachment(this.ess, NODE, true);

        this.menus.openPlayerPermissions(viewer, "NobodyHere");

        final MenuHolder page = this.holder(viewer);
        final List<String> entries = page.getEntries();
        assertEquals(1, entries.size(), "an offline page carries one line rather than an empty list: " + entries);
        assertEquals("offline", entries.get(0));
        assertTrue(this.lore(page, "offline").contains("NobodyHere"), "the line names the account");
    }

    @Test
    public void aViewerWithoutTheNodeIsRefusedInTheCommandsWords() {
        final PlayerMock viewer = this.player("PermViewer");
        final PermissionAttachment granted = viewer.addAttachment(this.ess, NODE, true);
        // /world refuses at its own node first, so the base node is held to reach the sub-command's refusal.
        viewer.addAttachment(this.ess, "essence.world", true);
        final PlayerMock target = this.player("PermTarget");
        this.menus.openPlayerDetail(viewer, target.getName(), MenuHolder.Type.PLAYERS);
        final MenuHolder page = this.holder(viewer);
        final int slot = page.getEntries().indexOf("permissions");

        // The page was built while the node was held, so the click reaches its own guard.
        granted.remove();
        this.server.dispatchCommand(viewer, "world settings permWorld difficulty");
        final List<String> commandSays = this.drain(viewer);
        assertFalse(commandSays.isEmpty(), "/world settings refuses a viewer who lacks its node");

        this.menus.handleClick(viewer, page, slot, ClickType.LEFT);

        assertEquals(this.renamed(commandSays), this.drain(viewer),
                "the page refuses with the wording and the Error: prefix the command layer uses");
        assertEquals(MenuHolder.Type.PLAYER_DETAIL, this.holder(viewer).getType(),
                "a refused click leaves the player page open");
    }

    /** The command layer's noPerm line for the node this page is gated on. */
    private List<String> renamed(final List<String> commandSays) {
        final List<String> renamed = new ArrayList<>();
        for (final String line : commandSays) {
            renamed.add(line.replace("essence.world.settings", NODE));
        }
        return renamed;
    }

    /** The essence.* nodes the server reports for a player, which is the answer the page is expected to give. */
    private List<String> heldEssenceNodes(final PlayerMock player) {
        final List<String> nodes = new ArrayList<>();
        for (final PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (info.getValue() && info.getPermission().startsWith("essence.")) {
                nodes.add(info.getPermission());
            }
        }
        Collections.sort(nodes, String.CASE_INSENSITIVE_ORDER);
        return nodes;
    }

    /** One gui.yml message with {source} filled, in the colours the page writes it. */
    private String hintWith(final String sourceKey) {
        final String hint = this.guiMessage("permissions-hint").replace("{source}", this.guiMessage(sourceKey));
        return ChatColor.translateAlternateColorCodes('&', hint);
    }

    private String guiMessage(final String key) {
        return this.ess.getGuiConfig().getConfig().getString("messages." + key, "");
    }

    /** The lore of one entry on a page, joined into one line. */
    private String lore(final MenuHolder holder, final String entry) {
        final int slot = holder.getEntries().indexOf(entry) - holder.getPage() * MenuHolder.PAGE_SIZE;
        final Inventory top = holder.getInventory();
        assertNotNull(top.getItem(slot), "expected an item for " + entry);
        assertNotNull(top.getItem(slot).getItemMeta(), "expected item meta for " + entry);
        final List<String> lore = top.getItem(slot).getItemMeta().getLore();
        return lore == null ? "" : String.join(" ", lore);
    }

    /** Reads everything a player was sent since the last drain, in order. */
    private List<String> drain(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private PlayerMock player(final String name) {
        this.serial++;
        return this.server.addPlayer(name + this.serial);
    }
}
