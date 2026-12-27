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
import dev.essence.core.Kit;
import dev.essence.core.TestTeardown;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.modules.CoreModule;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the kit and warp settings screens behind the Modules list: right-clicking kits or warps opens that module's
 * screen, and each edit writes the module's own file through the store's validated write path.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class KitWarpSettingsMenuTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("settingsWorld");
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

    @BeforeEach
    public void everyModuleStartsEnabledWithNoKitsOrWarps() throws Exception {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(this.configFile());
        for (final CoreModule module : CoreModule.values()) {
            config.set("modules." + module.id() + ".enabled", Boolean.TRUE);
        }
        config.save(this.configFile());
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.writeFile(new File(this.ess.getDataFolder(), "kits.yml"), "kits: {}\n");
        this.ess.getKits().reloadConfig();
        final File warps = new File(this.ess.getDataFolder(), "warps");
        final File[] files = warps.listFiles();
        if (files != null) {
            for (final File file : files) {
                if (file.getName().endsWith(".yml")) {
                    Files.delete(file.toPath());
                }
            }
        }
        this.ess.getWarps().reloadConfig();
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void aKitIsCreatedWithItsItemsAndDelayEditedAndDeletedFromTheModulesScreen() throws Exception {
        final PlayerMock player = this.editor("KitEditor");
        this.openModuleScreen(player, "kits");

        this.clickEntry(player, ".create");
        this.answer(player, "probe");
        this.answer(player, "stone 1");
        assertNotNull(this.ess.getKits().matchKit("probe"), "the create prompt did not write a kit: "
                + this.messages(player));
        assertEquals(new ArrayList<>(java.util.Collections.singletonList("stone 1")),
                new Kit("probe", this.ess).getItems(), "the first kit item was not written from the prompt");

        this.clickEntry(player, "probe");
        this.clickEntry(player, "item:0");
        this.answer(player, "stone 5");
        assertEquals("stone 5", new Kit("probe", this.ess).getItems().get(0),
                "editing an item through the GUI did not reach kits.yml: " + this.messages(player));

        this.clickEntry(player, "additem");
        this.answer(player, "dirt 2");
        assertEquals(2, new Kit("probe", this.ess).getItems().size(),
                "adding an item through the GUI did not append it: " + this.messages(player));

        this.clickEntry(player, "delay");
        this.answer(player, "30");
        final Object delay = this.ess.getKits().getKit("probe").get("delay");
        assertEquals(30L, delay instanceof Number ? ((Number) delay).longValue() : -1L,
                "the delay prompt did not write the kit cooldown: " + this.messages(player));

        this.clickEntry(player, "delete");
        this.answer(player, "probe");
        assertFalse(this.ess.getKits().getKitKeys().contains("probe"),
                "typing the id at the delete prompt did not remove the kit: " + this.messages(player));
    }

    @Test
    public void aRefusedKitWriteLeavesTheKitAloneAndSaysSo() throws Exception {
        final PlayerMock player = this.editor("KitRefused");
        this.ess.getKits().addKit("locked", java.util.Collections.singletonList("stone 1"), 5L);
        final File file = new File(this.ess.getDataFolder(), "kits.yml");
        assertTrue(file.setWritable(false), "could not make kits.yml read-only for the refusal case");
        try {
            this.openModuleScreen(player, "kits");
            this.clickEntry(player, "locked");
            this.clickEntry(player, "delay");
            this.answer(player, "45");
            final String said = String.join("\n", this.drain(player));
            assertTrue(said.contains("Not saved"), "a refused write has to tell the admin nothing was saved: " + said);
            final Object delay = this.ess.getKits().getKit("locked").get("delay");
            assertEquals(5L, delay instanceof Number ? ((Number) delay).longValue() : -1L,
                    "a refused write still changed the served kit delay");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void aWarpIsCreatedAndItsCategoryPermissionAndPositionAreEdited() throws Exception {
        final PlayerMock player = this.editor("WarpEditor");
        this.openModuleScreen(player, "warps");

        this.clickEntry(player, ".create");
        this.answer(player, "probe");
        assertTrue(this.ess.getWarps().isWarp("probe"), "the create prompt did not write a warp: "
                + this.messages(player));

        this.clickEntry(player, "probe");
        this.clickEntry(player, "category");
        this.answer(player, "hub");
        assertTrue(this.warpText("probe").contains("category: hub"),
                "the category prompt did not write the warp's category: " + this.warpText("probe"));

        this.clickEntry(player, "permission");
        this.answer(player, "essence.custom.probe");
        assertTrue(this.warpText("probe").contains("permission: essence.custom.probe"),
                "the permission prompt did not write the warp's node: " + this.warpText("probe"));

        final Location before = this.ess.getWarps().getWarp("probe");
        final Location moved = new Location(this.server.getWorld("settingsWorld"),
                before.getX() + 9.0, before.getY(), before.getZ() + 4.0);
        player.teleport(moved);
        this.openModuleScreen(player, "warps");
        this.clickEntry(player, "probe");
        this.clickEntry(player, "move");
        this.server.getScheduler().performTicks(1L);
        final Location after = this.ess.getWarps().getWarp("probe");
        assertEquals((int) Math.floor(moved.getX()), (int) Math.floor(after.getX()),
                "the move action did not anchor the warp where the player stands");

        this.clickEntry(player, "delete");
        this.answer(player, "probe");
        assertFalse(this.ess.getWarps().isWarp("probe"),
                "typing the name at the delete prompt did not remove the warp: " + this.messages(player));
    }

    @Test
    public void aRefusedWarpWriteLeavesTheWarpAloneAndSaysSo() throws Exception {
        final PlayerMock player = this.editor("WarpRefused");
        this.ess.getWarps().setWarp("locked", player.getLocation());
        final File file = new File(new File(this.ess.getDataFolder(), "warps"), "locked.yml");
        assertTrue(file.setWritable(false), "could not make locked.yml read-only for the refusal case");
        try {
            this.openModuleScreen(player, "warps");
            this.clickEntry(player, "locked");
            this.clickEntry(player, "category");
            this.answer(player, "hub");
            final String said = String.join("\n", this.drain(player));
            assertTrue(said.contains("Not saved"), "a refused write has to tell the admin nothing was saved: " + said);
            assertFalse(this.warpText("locked").contains("category: hub"),
                    "a refused write still changed the warp file");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void aPlayerWithoutTheModuleAdminNodeCannotOpenItsSettings() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        this.menus.open(plain, MenuHolder.Type.MAIN, 0);
        this.clickEntry(plain, "modules");
        this.rightClickEntry(plain, "kits");
        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("kits"),
                "a player without essence.createkit left the modules screen through the kits entry: "
                        + page.getEntries());
        final String said = this.messages(plain);
        assertTrue(said.contains("permission"), "the refusal should name the permission: " + said);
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

    private PlayerMock editor(final String name) {
        final PlayerMock player = this.server.addPlayer(name + ++this.serial);
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        attachment.setPermission("essence.createkit", true);
        attachment.setPermission("essence.delkit", true);
        attachment.setPermission("essence.setwarp", true);
        attachment.setPermission("essence.delwarp", true);
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
        final MenuHolder page = this.holder(player);
        assertTrue(page.getEntries().contains(".create"),
                "right-clicking " + moduleId + " did not open its settings screen: " + page.getEntries());
    }

    private void clickEntry(final PlayerMock player, final String entry) {
        this.clickOn(player, entry, ClickType.LEFT);
    }

    private void rightClickEntry(final PlayerMock player, final String entry) {
        this.clickOn(player, entry, ClickType.RIGHT);
    }

    private void clickOn(final PlayerMock player, final String entry, final ClickType click) {
        final MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        this.menus.handleClick(player, holder, index % MenuHolder.PAGE_SIZE, click);
    }

    private void answer(final PlayerMock player, final String text) {
        this.server.getScheduler().performTicks(1L);
        assertTrue(this.menus.handleChat(player, text), "the click did not leave a prompt to answer");
        this.server.getScheduler().performTicks(2L);
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private List<String> drain(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
    }

    private String messages(final PlayerMock player) {
        return String.join("\n", this.drain(player));
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private void writeFile(final File file, final String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private String warpText(final String name) throws IOException {
        final File file = new File(new File(this.ess.getDataFolder(), "warps"), name + ".yml");
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
