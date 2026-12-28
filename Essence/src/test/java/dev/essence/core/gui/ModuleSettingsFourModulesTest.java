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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.gui;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceConfiguration;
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
 * Pins the right-click key screens of the warnings, moderation, chat and afk modules: live values reach the running
 * config, bad answers are refused before the draft, list rows are read-only, and the screens stay usable while a
 * module is disabled.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleSettingsFourModulesTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("settingsWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
        this.shippedConfig = this.readBytes(this.configFile());
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void restoreTheShippedConfig() {
        try {
            Files.write(this.configFile().toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped config.yml", ex);
        }
        this.reloadConfig();
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void warningsScreenWritesNotifyStaffAndRefusesABadAnswer() {
        final PlayerMock player = this.editor("WarningsSettings");
        this.openModuleScreen(player, "warnings", "warnings.notify-staff");

        this.clickEntry(player, "warnings.notify-staff");
        this.answer(player, "false");
        assertFalse(this.config().getBoolean("warnings.notify-staff", true),
                "the warnings screen did not write notify-staff: " + this.messages(player));

        this.clickEntry(player, "warnings.notify-staff");
        this.answer(player, "maybe");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a non-boolean answer must say nothing changed: " + said);
        assertFalse(this.config().getBoolean("warnings.notify-staff", true),
                "a refused answer still changed notify-staff");
    }

    @Test
    public void moderationScreenWritesLimitsShowsListsReadOnlyAndRefusesOutOfRange() {
        final PlayerMock player = this.editor("ModerationSettings");
        this.openModuleScreen(player, "moderation", "max-mute-time");

        this.clickEntry(player, "max-mute-time");
        this.answer(player, "3600");
        assertEquals(3600L, this.config().getLong("max-mute-time", -1L),
                "the moderation screen did not write max-mute-time: " + this.messages(player));

        this.clickEntry(player, "max-tempban-time");
        this.answer(player, "-2");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "an out-of-range duration must say nothing changed: " + said);
        assertEquals(-1L, this.config().getLong("max-tempban-time", -1L),
                "a refused duration still changed max-tempban-time");

        this.openModuleScreen(player, "moderation", "mute-commands");
        this.clickEntry(player, "mute-commands");
        final String listSaid = this.messages(player);
        assertTrue(listSaid.contains("read only"), "the mute-commands list row must say it is read-only: " + listSaid);
        assertFalse(this.menus.handleChat(player, "other"),
                "clicking the read-only mute-commands row still left a prompt open");
    }

    @Test
    public void chatScreenWritesRadiusAndSwitchAndRefusesNegativeValues() {
        final PlayerMock player = this.editor("ChatSettings");
        this.openModuleScreen(player, "chat", "chat.radius");

        this.clickEntry(player, "chat.radius");
        this.answer(player, "100");
        assertEquals(100, this.config().getInt("chat.radius", -1),
                "the chat screen did not write chat.radius: " + this.messages(player));

        this.clickEntry(player, "chat.shout-default");
        this.answer(player, "true");
        assertTrue(this.config().getBoolean("chat.shout-default", false),
                "the chat screen did not write shout-default: " + this.messages(player));

        this.clickEntry(player, "chat.radius");
        this.answer(player, "-1");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a negative chat radius must say nothing changed: " + said);
        assertEquals(100, this.config().getInt("chat.radius", -1),
                "a refused chat radius reached the config");
    }

    @Test
    public void afkScreenWritesIntervalsRefusesZeroAndListsCommandsReadOnly() {
        final PlayerMock player = this.editor("AfkSettings");
        this.openModuleScreen(player, "afk", "auto-afk");

        this.clickEntry(player, "auto-afk");
        this.answer(player, "600");
        assertEquals(600L, this.config().getLong("auto-afk", -1L),
                "the afk screen did not write auto-afk: " + this.messages(player));

        this.clickEntry(player, "auto-afk-timeout");
        this.answer(player, "0");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a zero afk timeout must say nothing changed: " + said);
        assertEquals(-1L, this.config().getLong("auto-afk-timeout", -1L),
                "a refused afk timeout reached the config");

        this.openModuleScreen(player, "afk", "afk-timeout-commands");
        this.clickEntry(player, "afk-timeout-commands");
        final String listSaid = this.messages(player);
        assertTrue(listSaid.contains("read only"),
                "the afk-timeout-commands list row must say it is read-only: " + listSaid);
    }

    @Test
    public void everyScreenStaysAvailableWhileItsModuleIsDisabled() throws Exception {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(this.configFile());
        config.set("modules.warnings.enabled", Boolean.FALSE);
        config.set("modules.moderation.enabled", Boolean.FALSE);
        config.set("modules.chat.enabled", Boolean.FALSE);
        config.set("modules.afk.enabled", Boolean.FALSE);
        config.save(this.configFile());
        this.reloadConfig();
        this.server.getScheduler().performTicks(3L);

        final PlayerMock player = this.editor("DisabledModuleSettings");
        this.openModuleScreen(player, "warnings", "warnings.notify-staff");
        this.openModuleScreen(player, "moderation", "max-mute-time");
        this.openModuleScreen(player, "chat", "chat.radius");
        this.openModuleScreen(player, "afk", "auto-afk");
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotOpenTheScreen() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        this.menus.open(plain, MenuHolder.Type.MODULES, 0);
        this.rightClickEntry(plain, "afk");

        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("afk"),
                "a player without the config node left the modules screen through the afk entry: "
                        + page.getEntries());
        final String said = this.messages(plain);
        assertTrue(said.contains("essence.config.config.yml"),
                "the refusal should name the file's config node: " + said);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    private void reloadConfig() {
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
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
        assertTrue(page.getType() == MenuHolder.Type.MODULE_SETTINGS,
                "right-clicking " + moduleId + " did not open its settings screen: " + page.getType());
        assertTrue(page.getEntries().contains(expectedKey),
                "the " + moduleId + " screen does not offer " + expectedKey + ": " + page.getEntries());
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

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private byte[] readBytes(final File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read " + file, ex);
        }
    }
}
