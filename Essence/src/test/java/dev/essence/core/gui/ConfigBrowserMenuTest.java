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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.reload.ReloadResult;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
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

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the read-only config browser: the state each file is in on the configs page, and the keys a file's own page
 * shows with the value the plugin is serving and its type.
 *
 * <p>Two claims are the point of these cases and neither is assumed. The values come from the live store, so a file
 * edited on disk without a reload still shows the value the plugin runs on - that is asserted by editing the file and
 * checking the page does <em>not</em> move. And a file the reload refused says so, in the parser's own words, without
 * the screen having tried to read it itself.</p>
 *
 * <p>Fixtures follow the other GUI suites: a world before the plugin enables, {@code Essence.TESTING} cleared after
 * the load, and nodes granted by attachment rather than {@code op()}, which would hand out every {@code default: op}
 * node and make the gate cases pass without testing the gate.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ConfigBrowserMenuTest {

    private static final String FILE = "config.yml";
    private static final String FILE_NODE = "essence.config.config.yml";
    /** A scalar the shipped config.yml always has, so the case does not depend on a versioned default. */
    private static final String KEY = "teleport-safety";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("browseWorld");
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
    public void theConfigsPageListsEveryReloadableFileWithItsState() {
        final PlayerMock player = this.player("States");
        // Reloaded first, so the case reads the state of a file the plugin has just applied rather than whatever
        // another case in this class last wrote to the fixture.
        this.reloadOnly(FILE);

        this.menus.open(player, MenuHolder.Type.CONFIG, 0);
        final MenuHolder page = this.holder(player);

        final List<String> expected = new ArrayList<>();
        expected.add("all");
        expected.addAll(this.ess.getConfigReload().ids());
        assertEquals(expected, page.getEntries(), "the page is the reload service's own list, and reload-all first");
        final String lore = this.lore(page, FILE);
        assertTrue(lore.contains("Clean"), "an untouched file is clean: " + lore);
    }

    @Test
    public void aFileThatMovedSinceItsLastReloadSaysSo() {
        final PlayerMock player = this.player("Changed");
        final File file = new File(this.ess.getDataFolder(), "kits.yml");
        assertTrue(file.isFile(), "the fixture has a kits.yml to move");
        final long original = file.lastModified();
        assertTrue(file.setLastModified(System.currentTimeMillis() + 60000L), "the file's stamp moved");

        try {
            this.menus.open(player, MenuHolder.Type.CONFIG, 0);
            final String lore = this.lore(this.holder(player), "kits.yml");
            assertTrue(lore.contains("Changed since the last reload"),
                    "a file the plugin is not serving as it sits on disk says so: " + lore);
        } finally {
            file.setLastModified(original);
        }
    }

    @Test
    public void aFileTheReloadRefusedSaysSoInTheParsersWords() {
        final PlayerMock player = this.player("Refused");
        final File file = new File(this.ess.getDataFolder(), "tpr.yml");
        final String original;
        try {
            original = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            throw new AssertionError("the fixture has a tpr.yml to break", unreadable);
        }
        try {
            this.write(file, "a: [unclosed\n");
            this.reloadOnly("tpr.yml");

            // The service's own verdict is the expectation: the page must report it, not a verdict of its own.
            final ReloadResult result = this.ess.getConfigReload().lastResult("tpr.yml");
            assertNotNull(result, "the service recorded the failed reload");
            assertNotEquals(ReloadResult.Status.QUEUED, result.status(), "the broken file was not accepted");
            final String detail = result.problems().isEmpty()
                    ? String.valueOf(result.failure()) : result.problems().get(0).describe();
            assertFalse(detail.isEmpty() || "null".equals(detail), "the service has a reason worth showing");

            this.menus.open(player, MenuHolder.Type.CONFIG, 0);
            final String lore = this.lore(this.holder(player), "tpr.yml");
            final String state = result.status() == ReloadResult.Status.REFUSED
                    ? "Failed to parse" : "The reload failed";
            assertTrue(lore.contains(state), "the page reports the service's own state, " + state + ": " + lore);
            final String shown = detail.length() > 40 ? detail.substring(0, 40) : detail;
            assertTrue(lore.contains(shown), "and shows the service's own wording, not a summary of it: " + lore);
        } finally {
            this.write(file, original);
            this.reloadOnly("tpr.yml");
        }
    }

    @Test
    public void theLiveViewListsTheValuesThePluginIsServing() {
        final PlayerMock player = this.player("Live");
        player.addAttachment(this.ess, FILE_NODE, true);

        final MenuHolder page = this.pageHolding(player, FILE, KEY);
        assertTrue(page.getEntries().contains(KEY), "the file's keys are listed: " + page.getEntries());
        final String served = ((Settings) this.ess.getSettings()).getConfig().getString(KEY, "");
        assertFalse(served.isEmpty(), "the fixture's config.yml has the key this case reads");
        final String lore = this.lore(page, KEY);
        assertTrue(lore.contains(served), "the value shown is the one the store serves: " + lore);
        assertTrue(lore.contains("BOOLEAN"), "and its type is named: " + lore);
    }

    @Test
    public void theLiveViewDoesNotFollowTheFileWithoutAReload() {
        final PlayerMock player = this.player("Stale");
        player.addAttachment(this.ess, FILE_NODE, true);
        final File file = new File(this.ess.getDataFolder(), FILE);
        final String original;
        final String served;
        try {
            original = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            throw new AssertionError("the fixture has a config.yml to edit", unreadable);
        }
        served = ((Settings) this.ess.getSettings()).getConfig().getString(KEY, "");
        try {
            this.write(file, original.replace(KEY + ": " + served, KEY + ": " + ("true".equals(served) ? "false" : "true")));

            final String lore = this.lore(this.pageHolding(player, FILE, KEY), KEY);

            assertTrue(lore.contains(served),
                    "the page shows the running value, not the edited file's: " + lore);
        } finally {
            this.write(file, original);
        }
    }

    @Test
    public void eachFilesLiveViewIsGatedOnTheCommandLayersOwnNode() {
        final PlayerMock viewer = this.player("Gated");
        viewer.addAttachment(this.ess, "essence.config.kits.yml", true);
        this.menus.open(viewer, MenuHolder.Type.CONFIG_FILES, 0);
        final MenuHolder files = this.holder(viewer);
        final int slot = files.getEntries().indexOf(FILE);
        assertTrue(slot >= 0, "the file the case opens is on the list");

        this.menus.handleClick(viewer, files, slot, ClickType.RIGHT);

        final String said = this.drain(viewer).toString();
        assertTrue(said.contains(FILE_NODE), "the refusal names the file's own node: " + said);
        assertEquals(MenuHolder.Type.CONFIG_FILES, this.holder(viewer).getType(), "a refused click leaves the list");

        final PermissionAttachment granted = viewer.addAttachment(this.ess, FILE_NODE, true);
        this.menus.handleClick(viewer, this.holder(viewer), slot, ClickType.RIGHT);
        assertEquals(MenuHolder.Type.CONFIG_LIVE, this.holder(viewer).getType(), "with the node the view opens");
        assertEquals(FILE, this.holder(viewer).getTarget(), "and it is the file that was clicked");
        granted.remove();
    }

    private void write(final File file, final String text) {
        try {
            Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException failed) {
            throw new AssertionError("could not write " + file.getName(), failed);
        }
    }

    /** Reloads one file through the service and waits for its swap, so a case starts from an applied file. */
    private void reloadOnly(final String id) {
        this.ess.getConfigReload().reload(java.util.Collections.singletonList(id), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    /** Opens the page of a file that holds this key, so a long file is read where the key is drawn. */
    private MenuHolder pageHolding(final PlayerMock player, final String file, final String entry) {
        this.menus.open(player, MenuHolder.Type.CONFIG_LIVE, 0, file, null, MenuHolder.Type.CONFIG_FILES);
        final int index = this.holder(player).getEntries().indexOf(entry);
        assertTrue(index >= 0, "expected " + entry + " among the keys of " + file);
        if (index >= MenuHolder.PAGE_SIZE) {
            this.menus.open(player, MenuHolder.Type.CONFIG_LIVE, index / MenuHolder.PAGE_SIZE, file, null,
                    MenuHolder.Type.CONFIG_FILES);
        }
        return this.holder(player);
    }

    /** The lore of one entry on the page it is drawn on, joined into one line. */
    private String lore(final MenuHolder holder, final String entry) {
        final int index = holder.getEntries().indexOf(entry);
        final int slot = index - holder.getPage() * MenuHolder.PAGE_SIZE;
        assertTrue(index >= 0 && slot >= 0 && slot < MenuHolder.PAGE_SIZE,
                "expected " + entry + " on the page the holder is showing, found it at " + index + " of page "
                        + holder.getPage());
        final ItemStack stack = holder.getInventory().getItem(slot);
        assertNotNull(stack, "expected an item for " + entry);
        assertNotNull(stack.getItemMeta(), "expected item meta for " + entry);
        final List<String> lore = stack.getItemMeta().getLore();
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
