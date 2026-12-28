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
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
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
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the key screens of the help, selectors, protect and antibuild modules on the shared module settings screen:
 * a typed value reaches the running settings, a count or height outside its range and a switch that is neither true
 * nor false are refused before the file is touched, the selectors deny list is shown read-only, the screen still
 * edits while its module is off, and a player without the config node cannot open it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HelpSelectorsProtectAntibuildKeyScreensTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private byte[] shippedConfig;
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
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the shipped config.yml", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void restoreTheShippedConfig() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        Files.write(file.toPath(), this.shippedConfig);
        file.setWritable(true);
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theHelpScreenEditsItsSwitchesAndRefusesAToggleThatIsNeitherTrueNorFalse() {
        final PlayerMock player = this.editor("HelpSettings");
        this.openModuleScreen(player, "help", "non-ess-in-help");

        this.clickEntry(player, "non-ess-in-help");
        this.answer(player, "false");
        assertFalse(this.settings().showNonEssCommandsInHelp(),
                "the switch typed into the help screen did not reach the running settings: "
                        + this.messages(player));

        this.clickEntry(player, "hide-permissionless-help");
        this.answer(player, "maybe");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "the help screen accepted a switch that is neither true nor false: " + said);
        assertTrue(this.settings().hidePermissionlessHelp(),
                "a refused help switch still changed the running settings");
    }

    @Test
    public void theSelectorsScreenEditsTheDispatchLimitAndRefusesACountBelowOne() {
        final PlayerMock player = this.editor("SelectorSettings");
        this.openModuleScreen(player, "selectors", "selectors.max-dispatches");

        this.clickEntry(player, "selectors.max-dispatches");
        this.answer(player, "50");
        assertEquals(50, this.settings().getSelectorMaxDispatches(),
                "the dispatch limit typed into the selectors screen did not reach the running settings: "
                        + this.messages(player));

        this.clickEntry(player, "selectors.max-dispatches");
        this.answer(player, "0");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "the selectors screen accepted a dispatch limit below one: " + said);
        assertEquals(50, this.settings().getSelectorMaxDispatches(),
                "a refused dispatch limit still changed the running settings");
    }

    @Test
    public void theSelectorsDenyListIsShownReadOnly() {
        final PlayerMock player = this.editor("SelectorListRow");
        this.openModuleScreen(player, "selectors", "selectors.deny");

        this.clickEntry(player, "selectors.deny");

        final String said = this.messages(player);
        assertTrue(said.contains("read only") && said.contains("config.yml"),
                "the selectors deny list row did not say it is edited in config.yml: " + said);
        assertFalse(this.menus.handleChat(player, "other"),
                "clicking the read-only selectors deny list still left a prompt open");
        assertFalse(this.settings().getSelectorDenyList().isEmpty(),
                "the selectors deny list vanished after a read-only click");
    }

    @Test
    public void theProtectScreenEditsAPreventSwitchAndRefusesABadMaxHeight() {
        final PlayerMock player = this.editor("ProtectSettings");
        this.openModuleScreen(player, "protect", "protect.prevent.fire-spread");

        this.clickEntry(player, "protect.prevent.fire-spread");
        this.answer(player, "false");
        assertFalse(this.settings().getProtectBoolean("protect.prevent.fire-spread", true),
                "the prevent switch typed into the protect screen did not reach the running settings: "
                        + this.messages(player));

        this.clickEntry(player, "protect.creeper.max-height");
        this.answer(player, "tall");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "the protect screen accepted a max height that is not a number: " + said);
        assertEquals(-1, this.settings().getProtectCreeperMaxHeight(),
                "a refused creeper max height still changed the running settings");

        this.clickEntry(player, "protect.creeper.max-height");
        this.answer(player, "12");
        assertEquals(12, this.settings().getProtectCreeperMaxHeight(),
                "the max height typed into the protect screen did not reach the running settings: "
                        + this.messages(player));
    }

    @Test
    public void theAntibuildScreenEditsBuildProtectionAndRefusesAToggle() {
        final PlayerMock player = this.editor("AntiBuildSettings");
        this.openModuleScreen(player, "antibuild", "protect.disable.build");

        this.clickEntry(player, "protect.disable.build");
        this.answer(player, "false");
        assertFalse(this.settings().getProtectBoolean("protect.disable.build", true),
                "the build switch typed into the antibuild screen did not reach the running settings: "
                        + this.messages(player));

        this.clickEntry(player, "protect.disable.use");
        this.answer(player, "nope");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "the antibuild screen accepted a switch that is neither true nor false: " + said);
        assertTrue(this.settings().getProtectBoolean("protect.disable.use", true),
                "a refused antibuild switch still changed the running settings");
    }

    @Test
    public void theSelectorsScreenStillEditsWhileTheModuleIsOff() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.selectors.enabled", Boolean.FALSE);
        config.save(file);
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        assertFalse(this.ess.getModules().isEnabled("selectors"),
                "the fixture did not switch the selectors module off");

        final PlayerMock player = this.editor("SelectorsOff");
        this.openModuleScreen(player, "selectors", "selectors.max-dispatches");
        this.clickEntry(player, "selectors.max-dispatches");
        this.answer(player, "25");
        assertEquals(25, this.settings().getSelectorMaxDispatches(),
                "a switched-off selectors module could not have its setting edited: " + this.messages(player));
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotOpenTheScreen() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        this.menus.open(plain, MenuHolder.Type.MODULES, 0);
        this.rightClickEntry(plain, "protect");

        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("protect"),
                "a player without the config node left the modules screen through the protect entry: "
                        + page.getEntries());
        final String said = this.messages(plain);
        assertTrue(said.contains("essence.config.config.yml"),
                "the refusal should name the file's config node: " + said);
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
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
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId, final String expectedKey) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
        final MenuHolder page = this.holder(player);
        assertTrue(page.getEntries().contains(expectedKey),
                "right-clicking " + moduleId + " did not open its key screen: " + page.getEntries());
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
        final int page = index / MenuHolder.PAGE_SIZE;
        if (page != holder.getPage()) {
            this.menus.open(player, holder.getType(), page, holder.getTarget(), holder.getCategory(),
                    holder.getParent());
        }
        this.menus.handleClick(player, this.holder(player), index % MenuHolder.PAGE_SIZE, click);
    }

    /** Answers the pending prompt and lets the scheduled write run. */
    private void answer(final PlayerMock player, final String text) {
        assertTrue(this.menus.handleChat(player, text), "the click did not leave a prompt to answer");
        this.server.getScheduler().performTicks(4L);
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
}
