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
import dev.essence.core.modules.CoreModule;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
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
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the modules screen: every registered module is listed with the state the plugin is running on, a click flips
 * {@code modules.<id>.enabled} through the same saved-and-reloaded config path the configs page uses, the command gate
 * follows, and a write the file refuses leaves the switch where it was and tells the admin.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModulesMenuTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("modulesWorld");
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
    public void everyModuleStartsEnabled() throws Exception {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(this.configFile());
        for (final CoreModule module : CoreModule.values()) {
            config.set("modules." + module.id() + ".enabled", Boolean.TRUE);
        }
        config.save(this.configFile());
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        for (final CoreModule module : CoreModule.values()) {
            assertTrue(this.ess.getModules().isEnabled(module.id()),
                    "the fixture did not start with module " + module.id() + " enabled");
        }
    }

    @Test
    public void everyRegisteredModuleIsListedOnTheModulesScreen() {
        final PlayerMock player = this.editor("Lister");
        this.openScreen(player);

        final List<String> expected = new ArrayList<>();
        for (final CoreModule module : CoreModule.values()) {
            expected.add(module.id());
        }
        assertEquals(expected, this.holder(player).getEntries(),
                "the modules screen does not list every registered module in registry order");
    }

    @Test
    public void aClickWritesTheSwitchAndTheGateFollowsTheReload() throws Exception {
        final PlayerMock player = this.editor("Toggler");
        this.openScreen(player);
        this.clickEntry(player, "afk");
        this.server.getScheduler().performTicks(5L);

        assertFalse(this.ess.getModules().isEnabled("afk"), "the module stayed on after the screen switched it off");
        assertFalse(this.ess.getModules().isCommandEnabled("afk"),
                "the afk command stayed available while the module was switched off");
        assertFalse(YamlConfiguration.loadConfiguration(this.configFile())
                        .getBoolean("modules.afk.enabled", true),
                "modules.afk.enabled was not written to config.yml by the screen");
        final String off = String.join("\n", this.drain(player));
        assertTrue(off.contains("afk") && off.contains("is now disabled."),
                "the admin was not told the module is off: " + off);
        assertTrue(this.holder(player).getEntries().contains("afk"),
                "the modules screen did not come back after the reload");
        assertTrue(this.lore(this.holder(player), "afk").contains("Disabled"),
                "the redrawn screen still shows the old state: " + this.lore(this.holder(player), "afk"));

        this.clickEntry(player, "afk");
        this.server.getScheduler().performTicks(5L);

        assertTrue(this.ess.getModules().isEnabled("afk"), "the module stayed off after the screen switched it on");
        assertTrue(this.ess.getModules().isCommandEnabled("afk"),
                "the afk command stayed blocked after the module was switched on");
        assertTrue(YamlConfiguration.loadConfiguration(this.configFile())
                        .getBoolean("modules.afk.enabled", false),
                "modules.afk.enabled=true was not written to config.yml by the screen");
        final String on = String.join("\n", this.drain(player));
        assertTrue(on.contains("afk") && on.contains("is now enabled."),
                "the admin was not told the module is on: " + on);
    }

    @Test
    public void aRefusedWriteLeavesTheSwitchAloneAndSaysSo() throws Exception {
        final PlayerMock player = this.editor("Refused");
        final File file = this.configFile();
        assertTrue(file.setWritable(false), "could not make config.yml read-only for the refusal case");
        try {
            this.openScreen(player);
            this.clickEntry(player, "afk");
            this.server.getScheduler().performTicks(5L);

            final String said = String.join("\n", this.drain(player));
            assertTrue(said.contains("Not saved"), "a refused write has to tell the admin nothing was saved: " + said);
            assertTrue(this.ess.getModules().isEnabled("afk"),
                    "the module switched off even though the write was refused");
            assertTrue(YamlConfiguration.loadConfiguration(file).getBoolean("modules.afk.enabled", true),
                    "a refused write still changed modules.afk.enabled on disk");
        } finally {
            file.setWritable(true);
        }
        this.clearBackups();
    }

    @Test
    public void theMainMenuOffersTheScreenOnlyToAHolderOfTheConfigNode() {
        final PlayerMock editor = this.editor("Offered");
        this.menus.open(editor, MenuHolder.Type.MAIN, 0);
        assertTrue(this.holder(editor).getEntries().contains("modules"),
                "the main menu does not offer the modules screen to an admin who may edit config.yml");

        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        this.menus.open(plain, MenuHolder.Type.MAIN, 0);
        assertFalse(this.holder(plain).getEntries().contains("modules"),
                "the main menu offers the modules screen to a player without essence.config.config.yml");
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
        attachment.setPermission("essence.reload", true);
        attachment.setPermission("essence.config.config.yml", true);
        return player;
    }

    private void openScreen(final PlayerMock player) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        final MenuHolder page = this.holder(player);
        final List<String> expected = new ArrayList<>();
        for (final CoreModule module : CoreModule.values()) {
            expected.add(module.id());
        }
        assertEquals(expected, page.getEntries(),
                "the main menu did not open the modules screen: " + this.messages(player));
    }

    private void clickEntry(final PlayerMock player, final String entry) {
        final MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        this.menus.handleClick(player, holder, index % MenuHolder.PAGE_SIZE, ClickType.LEFT);
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private String lore(final MenuHolder holder, final String entry) {
        final int index = holder.getEntries().indexOf(entry);
        final int slot = index - holder.getPage() * MenuHolder.PAGE_SIZE;
        assertTrue(index >= 0 && slot >= 0 && slot < MenuHolder.PAGE_SIZE,
                "expected " + entry + " on the page the holder is showing");
        final ItemStack stack = holder.getInventory().getItem(slot);
        assertNotNull(stack, "expected an item for " + entry);
        assertNotNull(stack.getItemMeta(), "expected item meta for " + entry);
        final List<String> lore = stack.getItemMeta().getLore();
        return lore == null ? "" : String.join(" ", lore);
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

    private void clearBackups() throws IOException {
        final File folder = this.ess.getDataFolder();
        final File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        for (final File file : files) {
            if (file.getName().startsWith("config.yml.") && file.getName().endsWith(".bak")) {
                Files.delete(file.toPath());
            }
        }
    }
}
