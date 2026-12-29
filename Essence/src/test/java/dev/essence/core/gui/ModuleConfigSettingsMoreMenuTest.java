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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the right-click settings screens of the punishments, mail, tickets and jails modules: each screen lists that
 * module's keys with their live values, a new value reaches the store the plugin is running on, a value the config
 * reader refuses never reaches the file and the admin is told why, and the screen stays writable while its module
 * is off.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleConfigSettingsMoreMenuTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("moreSettingsWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
        this.shippedConfig = readConfig();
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
            Files.write(configFile().toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped config.yml", ex);
        }
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void thePunishmentScreenWritesTheHistoryLimitThroughTheConfigEditor() {
        final PlayerMock player = this.editor("PunishSettings");
        this.openModuleScreen(player, "punishments", "punishments.history-limit");
        this.clickEntry(player, "punishments.history-limit");
        this.answer(player, "25");
        assertEquals(25, this.ess.getPunishments().historyLimit(),
                "the history limit typed into the screen did not reach the store: " + this.messages(player));
    }

    @Test
    public void aWordTheHistoryLimitCannotTakeIsRefusedBeforeTheFileIsWritten() throws Exception {
        final PlayerMock player = this.editor("PunishRefused");
        this.openModuleScreen(player, "punishments", "punishments.history-limit");
        final byte[] original = this.readConfig();
        this.clickEntry(player, "punishments.history-limit");
        this.answer(player, "many");

        final String said = this.messages(player);
        assertTrue(said.contains("punishments.history-limit") && said.contains("a whole number from 0"),
                "the refusal has to name the key and what it takes: " + said);
        assertArrayEquals(original, this.readConfig(),
                "a refused value reached config.yml, so the check did not run before the write");
        assertEquals(50, this.ess.getPunishments().historyLimit(),
                "a refused write still changed the limit the history runs on");
    }

    @Test
    public void theMailScreenWritesTheAttachmentSwitchAndRefusesAValueItCannotTake() throws Exception {
        final PlayerMock player = this.editor("MailSettings");
        this.openModuleScreen(player, "mail", "mail.attachments.enabled");
        this.clickEntry(player, "mail.attachments.enabled");
        this.answer(player, "false");
        assertFalse(this.config().getBoolean("mail.attachments.enabled", true),
                "the attachment switch typed into the screen never reached config.yml: " + this.messages(player));

        this.openModuleScreen(player, "mail", "mail.attachments.enabled");
        final byte[] original = this.readConfig();
        this.clickEntry(player, "mail.attachments.enabled");
        this.answer(player, "maybe");
        final String said = this.messages(player);
        assertTrue(said.contains("mail.attachments.enabled") && said.contains("true or false"),
                "the refusal has to name the key and what it takes: " + said);
        assertArrayEquals(original, this.readConfig(),
                "a refused switch value reached config.yml");
    }

    @Test
    public void theTicketScreenWritesTheCooldownAndRefusesANegative() throws Exception {
        final PlayerMock player = this.editor("TicketSettings");
        this.openModuleScreen(player, "tickets", "tickets.cooldown-seconds");
        this.clickEntry(player, "tickets.cooldown-seconds");
        this.answer(player, "30");
        assertEquals(30, this.ess.getTickets().cooldownSeconds(),
                "the cooldown typed into the screen did not reach the ticket store: " + this.messages(player));

        this.openModuleScreen(player, "tickets", "tickets.cooldown-seconds");
        final byte[] original = this.readConfig();
        this.clickEntry(player, "tickets.cooldown-seconds");
        this.answer(player, "-5");
        final String said = this.messages(player);
        assertTrue(said.contains("tickets.cooldown-seconds") && said.contains("a number of seconds from 0"),
                "a negative cooldown was not refused with the reason: " + said);
        assertArrayEquals(original, this.readConfig(),
                "a refused cooldown reached config.yml");
    }

    @Test
    public void theJailScreenWritesTheOnlineTimeFlagAndRefusesAnUnknownRelease() throws Exception {
        final PlayerMock player = this.editor("JailSettings");
        this.openModuleScreen(player, "jails", "jail-online-time");
        this.clickEntry(player, "jail-online-time");
        this.answer(player, "true");
        assertTrue(this.ess.getSettings().isJailOnlineTime(),
                "the online-time switch typed into the screen never reached the settings: " + this.messages(player));

        this.openModuleScreen(player, "jails", "jail-online-time");
        final byte[] original = this.readConfig();
        this.clickEntry(player, "teleport-when-freed");
        this.answer(player, "nowhere");
        final String said = this.messages(player);
        assertTrue(said.contains("back, off or a policy name"),
                "an unknown release target was not refused with the reader's reason: " + said);
        assertArrayEquals(original, this.readConfig(),
                "a refused release target reached config.yml");
    }

    @Test
    public void theScreenStaysWritableWhileTheModuleIsOff() {
        this.setConfigBoolean("modules.punishments.enabled", false);
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);

        final PlayerMock player = this.editor("OffSettings");
        this.openModuleScreen(player, "punishments", "punishments.history-limit");
        this.clickEntry(player, "punishments.history-limit");
        this.answer(player, "30");
        assertEquals(30, this.ess.getPunishments().historyLimit(),
                "the screen refused an edit while its module was off: " + this.messages(player));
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

    private void openModuleScreen(final PlayerMock player, final String moduleId, final String firstKey) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
        final MenuHolder page = this.holder(player);
        assertTrue(page.getType() == MenuHolder.Type.MODULE_SETTINGS,
                "right-clicking " + moduleId + " did not open its settings screen: " + page.getType());
        assertTrue(page.getEntries().contains(firstKey),
                "the " + moduleId + " screen does not offer " + firstKey + ": " + page.getEntries());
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

    /** Answers the pending prompt and lets the scheduled write run. */
    private void answer(final PlayerMock player, final String text) {
        assertTrue(this.menus.handleChat(player, text), "the click did not leave a prompt to answer");
        this.server.getScheduler().performTicks(3L);
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private String messages(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return String.join("\n", messages);
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private byte[] readConfig() {
        try {
            return Files.readAllBytes(configFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    private dev.essence.core.config.EssenceConfiguration config() {
        return ((dev.essence.core.Settings) this.ess.getSettings()).getConfig();
    }

    private void setConfigBoolean(final String path, final boolean value) {
        final org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(configFile());
        config.set(path, value);
        try {
            config.save(configFile());
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + path + " into config.yml for the case", ex);
        }
    }
}
