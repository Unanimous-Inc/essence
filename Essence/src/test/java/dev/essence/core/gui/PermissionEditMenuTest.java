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
import org.bukkit.Bukkit;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the editing half of the permissions page: one node for one player, written through a permissions plugin and
 * redrawn from what the server reports afterwards.
 *
 * <p>A real permissions plugin cannot be hosted by mockbukkit, so the write path is driven through the page's one seam
 * with a fake - and the fake is also how the two claims that matter are checked. First, that the page waits for the
 * plugin's answer and then re-reads the server rather than trusting the request: a fake that accepts the call and
 * writes nothing must leave the page without the node, and say so. Second, that nothing reaches the fake at all when
 * the node is not one Essence declares, when it is a wildcard, when it is one of the screen's own nodes, or when the
 * viewer is the player they are editing.</p>
 *
 * <p>Fixtures follow the other GUI suites: a world before the plugin enables, {@code Essence.TESTING} cleared after
 * the load, and nodes granted by attachment rather than {@code op()}, which would hand out every {@code default: op}
 * node and make half these cases pass without testing the gate.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PermissionEditMenuTest {

    private static final String VIEW_NODE = "essence.gui.permissions";
    private static final String EDIT_NODE = "essence.gui.permissions.edit";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("editWorld");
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
    public void aServerWithoutAPermissionsPluginSaysItCanOnlyRead() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        editor.available = false;
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("NoPlugin");
        final PlayerMock target = this.player("Target");

        this.menus.openPlayerPermissions(viewer, target.getName());
        final MenuHolder page = this.holder(viewer);

        assertFalse(this.shows(page, MenuHolder.SLOT_ACTION, "Grant a node"), "no grant button without a plugin");
        assertTrue(this.shows(page, MenuHolder.SLOT_ACTION_2, "View only"), "the page says it can only read");
        assertTrue(this.loreAt(page, MenuHolder.SLOT_ACTION_2).contains("not changed"),
                "the page says plainly that it cannot edit: " + this.loreAt(page, MenuHolder.SLOT_ACTION_2));

        this.menus.handleClick(viewer, page, MenuHolder.SLOT_ACTION, ClickType.LEFT);

        assertFalse(this.menus.handleChat(viewer, "essence.fly"), "and the button opens no prompt to type a node into");
        assertNull(editor.lastNode, "nothing was written");
    }

    @Test
    public void aViewerWithoutTheEditingNodeIsRefusedInTheCommandsWords() {
        this.menus.setPermissionEditor(new FakeEditor(this.ess, true));
        final PlayerMock viewer = this.player("ReadOnly");
        viewer.addAttachment(this.ess, VIEW_NODE, true);
        final PlayerMock target = this.player("Target");

        this.menus.openPlayerPermissions(viewer, target.getName());
        final MenuHolder page = this.holder(viewer);
        assertFalse(this.shows(page, MenuHolder.SLOT_ACTION, "Grant a node"), "reading does not imply editing");

        this.menus.runPermissionWrite(viewer, target.getName(), "essence.fly", true);

        final String said = this.drain(viewer).toString();
        assertTrue(said.contains(EDIT_NODE), "the refusal names the editing node: " + said);
    }

    @Test
    public void anUndeclaredNodeIsRefusedAndNothingIsWritten() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("Undeclared");
        final PlayerMock target = this.player("Target");

        this.menus.runPermissionWrite(viewer, target.getName(), "essence.notDeclaredAnywhere", true);

        final String said = this.drain(viewer).toString();
        // Nodes are matched as the server matches them - lowercased - so the refusal names that form.
        assertTrue(said.contains("essence.notdeclaredanywhere"), "the refusal names the node: " + said);
        assertTrue(said.contains("does not declare"), "and says why: " + said);
        assertNull(editor.lastNode, "an undeclared node never reaches the permissions plugin");
    }

    @Test
    public void aWildcardIsNeverWritten() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("Wildcard");
        final PlayerMock target = this.player("Target");

        this.menus.runPermissionWrite(viewer, target.getName(), "essence.*", true);

        final String said = this.drain(viewer).toString();
        assertTrue(said.contains("Wildcard"), "a wildcard is refused as one: " + said);
        assertNull(editor.lastNode, "no wildcard is ever written, not even Essence's own");
    }

    @Test
    public void aViewerCannotChangeTheirOwnPermissions() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("SelfEdit");

        this.menus.runPermissionWrite(viewer, viewer.getName(), "essence.fly", true);

        final String said = this.drain(viewer).toString();
        assertTrue(said.contains("your own permissions"), "editing yourself is refused: " + said);
        assertNull(editor.lastNode, "and nothing was written");
    }

    @Test
    public void theEditingNodesCannotBeChangedThroughTheScreen() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("Reserved");
        final PlayerMock target = this.player("Target");

        this.menus.runPermissionWrite(viewer, target.getName(), EDIT_NODE, true);
        assertTrue(this.drain(viewer).toString().contains("this screen needs"),
                "the editing node cannot be handed out by the screen that needs it");

        this.menus.runPermissionWrite(viewer, target.getName(), VIEW_NODE, true);
        assertTrue(this.drain(viewer).toString().contains("this screen needs"),
                "and neither can the reading node");

        assertNull(editor.lastNode, "neither attempt reached the permissions plugin");
    }

    @Test
    public void theGrantButtonAsksForANodeAndWritesItThroughTheEditor() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("Granter");
        final PlayerMock target = this.player("Target");

        this.menus.openPlayerPermissions(viewer, target.getName());
        final MenuHolder page = this.holder(viewer);
        assertTrue(this.shows(page, MenuHolder.SLOT_ACTION, "Grant a node"), "the grant button is offered");

        this.menus.handleClick(viewer, page, MenuHolder.SLOT_ACTION, ClickType.LEFT);
        assertTrue(this.menus.handleChat(viewer, "essence.fly"), "the button asks for a node");
        this.server.getScheduler().performTicks(3L);

        assertEquals(target.getName(), editor.lastTarget, "the node is written for the page's player");
        assertEquals("essence.fly", editor.lastNode, "and it is the node that was typed");
        assertEquals(Boolean.TRUE, editor.lastValue, "granting");

        // The page waits for the plugin: it is still the one drawn before the write until the plugin answers.
        editor.answer();

        final MenuHolder after = this.holder(viewer);
        assertEquals(MenuHolder.Type.PERMISSIONS, after.getType(), "the page is drawn again afterwards");
        assertTrue(after.getEntries().contains("essence.fly"),
                "the page shows what the server reports after the write: " + after.getEntries());
    }

    @Test
    public void aRevokeClickWritesThroughTheEditorAndThePageFollowsTheServer() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("Revoker");
        final PlayerMock target = this.player("Target");

        this.menus.runPermissionWrite(viewer, target.getName(), "essence.home", true);
        editor.answer();
        this.menus.openPlayerPermissions(viewer, target.getName());
        final MenuHolder page = this.holder(viewer);
        assertTrue(page.getEntries().contains("essence.home"), "the granted node is on the page");

        this.menus.handleClick(viewer, page, page.getEntries().indexOf("essence.home"), ClickType.RIGHT);

        assertEquals(Boolean.FALSE, editor.lastValue, "a right click revokes");
        assertEquals("essence.home", editor.lastNode, "the node under the pointer");
        editor.answer();

        assertFalse(this.holder(viewer).getEntries().contains("essence.home"),
                "the page drops the node the server no longer reports");
    }

    /**
     * A row says {@code Right-click to revoke} only where a right click can revoke. The page lists every
     * {@code essence.*} node the account holds, wildcards included, and the write refuses a wildcard
     * (permissionEditProblem), so the hint on that row promised a click that always answered "Wildcards".
     */
    @Test
    public void aWildcardRowDoesNotInviteARevokeThatCanNeverHappen() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("Honest");
        final PlayerMock target = this.player("Wildholder");
        target.addAttachment(this.ess, "essence.*", true);
        target.addAttachment(this.ess, "essence.fly", true);

        this.menus.openPlayerPermissions(viewer, target.getName());
        final MenuHolder page = this.holder(viewer);
        assertTrue(page.getEntries().contains("essence.fly"), "a held node is listed: " + page.getEntries());
        assertTrue(page.getEntries().contains("essence.*"), "the wildcard the account holds is listed too: "
                + page.getEntries());

        assertTrue(this.loreAt(page, page.getEntries().indexOf("essence.fly")).contains("Right-click to revoke"),
                "a node the editor may write says how to take it away");
        assertFalse(this.loreAt(page, page.getEntries().indexOf("essence.*")).contains("Right-click to revoke"),
                "a wildcard cannot be written, so its row does not ask for the click that refuses");
    }

    @Test
    public void thePageShowsThePluginsAnswerNotTheRequest() {
        // A plugin that takes the call and writes nothing: the page must not believe the request.
        final FakeEditor editor = new FakeEditor(this.ess, false);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("Sceptic");
        final PlayerMock target = this.player("Target");

        this.menus.runPermissionWrite(viewer, target.getName(), "essence.warp", true);
        editor.answer();

        final String said = this.drain(viewer).toString();
        assertTrue(said.contains("does not report"), "the notice says what the server reports: " + said);
        assertFalse(this.holder(viewer).getEntries().contains("essence.warp"),
                "and the page shows the server's answer, not the request");
    }

    /**
     * A grant for an account the server has not loaded. LuckPerms writes for an offline user and the write lands, but
     * the page can only re-read the permissions the server reports for a player it has loaded, so there is nothing to
     * re-read: the answer has to be that, not the claim that the server reports the node absent.
     */
    @Test
    public void aGrantForAnUnloadedAccountIsNotReportedAsAbsent() {
        final FakeEditor editor = new FakeEditor(this.ess, true);
        this.menus.setPermissionEditor(editor);
        final PlayerMock viewer = this.editor("OfflineGrant");

        this.menus.runPermissionWrite(viewer, "NotLoaded", "essence.fly", true);
        editor.answer();

        assertEquals("NotLoaded", editor.lastTarget, "the write went to the account the page named");
        final String said = this.drain(viewer).toString();
        assertTrue(said.contains("not loaded"), "the answer says the account is not loaded to be asked: " + said);
        assertFalse(said.contains("does not report"),
                "and does not claim the server reports the node absent, which it never asked: " + said);
    }

    /** The editing node and the reading node, which an operator would hold together. */
    private PlayerMock editor(final String name) {
        final PlayerMock player = this.player(name);
        player.addAttachment(this.ess, VIEW_NODE, true);
        player.addAttachment(this.ess, EDIT_NODE, true);
        return player;
    }

    private boolean shows(final MenuHolder holder, final int slot, final String text) {
        final String display = this.displayName(holder, slot);
        return display != null && display.contains(text);
    }

    private String displayName(final MenuHolder holder, final int slot) {
        final ItemStack stack = holder.getInventory().getItem(slot);
        if (stack == null || stack.getItemMeta() == null) {
            return null;
        }
        return stack.getItemMeta().getDisplayName();
    }

    private String loreAt(final MenuHolder holder, final int slot) {
        final ItemStack stack = holder.getInventory().getItem(slot);
        if (stack == null || stack.getItemMeta() == null || stack.getItemMeta().getLore() == null) {
            return "";
        }
        return String.join(" ", stack.getItemMeta().getLore());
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

    /**
     * Stands in for a permissions plugin's API: it records the call, writes through the server's own permission
     * attachments, and answers only when the test says so - which is how the page is proven to wait for the plugin
     * rather than redraw on its own request.
     */
    private static final class FakeEditor implements PermissionEditor {

        private final Essence ess;
        private final Map<String, PermissionAttachment> applied = new HashMap<>();
        private final boolean writes;
        private boolean available = true;
        private String lastTarget;
        private String lastNode;
        private Boolean lastValue;
        private Runnable waiting;

        FakeEditor(final Essence ess, final boolean writes) {
            this.ess = ess;
            this.writes = writes;
        }

        @Override
        public boolean isAvailable() {
            return this.available;
        }

        @Override
        public String pluginName() {
            return "FakePerms";
        }

        @Override
        public void setPermission(final String target, final String node, final boolean value, final Runnable afterWrite) {
            this.lastTarget = target;
            this.lastNode = node;
            this.lastValue = Boolean.valueOf(value);
            this.waiting = afterWrite;
            if (!this.writes) {
                return;
            }
            final PlayerMock player = (PlayerMock) Bukkit.getPlayerExact(target);
            if (player == null) {
                return;
            }
            if (value) {
                this.applied.put(node, player.addAttachment(this.ess, node, true));
            } else {
                final PermissionAttachment attachment = this.applied.remove(node);
                if (attachment != null) {
                    attachment.remove();
                }
            }
        }

        void answer() {
            final Runnable waiting = this.waiting;
            this.waiting = null;
            if (waiting != null) {
                waiting.run();
            }
        }
    }
}
