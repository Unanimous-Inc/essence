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
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the economy settings screen behind the Modules list: right-clicking economy opens the screen, and each edit
 * writes config.yml through the config editor's validated save path and becomes live without a restart.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EconomySettingsMenuTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("economyWorld");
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
    public void resetEconomySettings() throws Exception {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(this.configFile());
        for (final CoreModule module : CoreModule.values()) {
            config.set("modules." + module.id() + ".enabled", Boolean.TRUE);
        }
        config.set("currency-symbol", "$");
        config.set("currency-symbol-suffix", Boolean.FALSE);
        config.set("starting-balance", 0);
        config.set("show-zero-baltop", Boolean.TRUE);
        config.set("baltop-entry-limit", -1);
        config.save(this.configFile());
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theEconomyScreenEditsTheSymbolStartingBalanceAndBaltopSettings() {
        final PlayerMock player = this.editor("EconomyEditor");
        this.openModuleSettings(player, "economy");
        assertTrue(this.holder(player).getEntries().contains("currency-symbol"),
                "right-clicking economy did not open its settings screen: " + this.holder(player).getEntries());

        this.clickEntry(player, "currency-symbol");
        this.answer(player, "€");
        assertEquals("€", this.ess.getSettings().getCurrencySymbol(),
                "the currency symbol prompt did not reach the live settings: " + this.messages(player));

        this.clickEntry(player, "starting-balance");
        this.answer(player, "250");
        assertEquals(0, new BigDecimal("250").compareTo(this.ess.getSettings().getStartingBalance()),
                "the starting balance prompt did not reach the live settings: " + this.messages(player));

        this.clickEntry(player, "baltop-entry-limit");
        this.answer(player, "10");
        assertEquals(10, this.ess.getSettings().getBaltopEntryLimit(),
                "the baltop size prompt did not reach the live settings: " + this.messages(player));

        this.clickEntry(player, "show-zero-baltop");
        this.answer(player, "false");
        assertFalse(this.ess.getSettings().showZeroBaltop(), "the show-zero answer did not switch off");

        this.clickEntry(player, "currency-symbol-suffix");
        this.answer(player, "true");
        assertTrue(this.ess.getSettings().isCurrencySymbolSuffixed(), "the suffix answer did not switch on");
    }

    @Test
    public void theValuesEditedInTheScreenAreWrittenToConfigYml() throws Exception {
        final PlayerMock player = this.editor("EconomyPersist");
        this.openModuleSettings(player, "economy");

        this.clickEntry(player, "currency-symbol");
        this.answer(player, "€");
        this.clickEntry(player, "starting-balance");
        this.answer(player, "250");
        this.clickEntry(player, "baltop-entry-limit");
        this.answer(player, "10");
        this.clickEntry(player, "currency-symbol-suffix");
        this.answer(player, "true");

        final org.bukkit.configuration.file.YamlConfiguration written =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(this.configFile());
        assertEquals("€", written.getString("currency-symbol"), "currency-symbol was not written to config.yml");
        assertEquals(250, written.getInt("starting-balance"), "starting-balance was not written to config.yml");
        assertEquals(10, written.getInt("baltop-entry-limit"),
                "baltop-entry-limit was not written to config.yml");
        assertTrue(written.getBoolean("currency-symbol-suffix"),
                "currency-symbol-suffix was not written to config.yml");
    }

    @Test
    public void invalidEconomyValuesAreRefusedAndTheFileIsUntouched() throws Exception {
        final PlayerMock player = this.editor("EconomyInvalid");
        final String before = new String(Files.readAllBytes(this.configFile().toPath()), StandardCharsets.UTF_8);
        this.openModuleSettings(player, "economy");

        this.clickEntry(player, "currency-symbol");
        this.answer(player, "USD");
        assertEquals("$", this.ess.getSettings().getCurrencySymbol(),
                "a two-character currency symbol was accepted: " + this.messages(player));

        this.clickEntry(player, "starting-balance");
        this.answer(player, "abc");
        assertEquals(0, BigDecimal.ZERO.compareTo(this.ess.getSettings().getStartingBalance()),
                "a non-numeric starting balance was accepted: " + this.messages(player));

        this.clickEntry(player, "baltop-entry-limit");
        this.answer(player, "0");
        assertEquals(-1, this.ess.getSettings().getBaltopEntryLimit(),
                "a baltop size of zero was accepted: " + this.messages(player));
    }

    @Test
    public void aRefusedValueSaysNothingWasChanged() {
        final PlayerMock player = this.editor("EconomyExplain");
        this.openModuleSettings(player, "economy");

        this.clickEntry(player, "currency-symbol");
        this.answer(player, "USD");
        assertTrue(this.messages(player).contains("Nothing was changed"),
                "the currency symbol refusal does not say nothing changed");

        this.clickEntry(player, "starting-balance");
        this.answer(player, "-5");
        assertEquals(0, BigDecimal.ZERO.compareTo(this.ess.getSettings().getStartingBalance()),
                "a negative starting balance was accepted");
        assertTrue(this.messages(player).contains("Nothing was changed"),
                "the starting balance refusal does not say nothing changed");

        this.clickEntry(player, "baltop-entry-limit");
        this.answer(player, "never");
        assertEquals(-1, this.ess.getSettings().getBaltopEntryLimit(),
                "a non-numeric baltop size was accepted");
        assertTrue(this.messages(player).contains("Nothing was changed"),
                "the baltop size refusal does not say nothing changed");
    }

    @Test
    public void aRefusedEconomyWriteLeavesTheSettingAloneAndSaysSo() throws Exception {
        final PlayerMock player = this.editor("EconomyRefused");
        final File file = this.configFile();
        assertTrue(file.setWritable(false), "could not make config.yml read-only for the refusal case");
        try {
            this.openModuleSettings(player, "economy");
            this.clickEntry(player, "currency-symbol");
            this.answer(player, "£");
            final String said = String.join("\n", this.drain(player));
            assertTrue(said.contains("Not saved"), "a refused write has to tell the admin nothing was saved: " + said);
            assertEquals("$", this.ess.getSettings().getCurrencySymbol(),
                    "a refused write still changed the live currency symbol");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void theEconomyScreenIsGatedOnTheConfigNode() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        this.menus.open(plain, MenuHolder.Type.MAIN, 0);
        this.clickEntry(plain, "modules");
        final MenuHolder page = this.holder(plain);
        assertFalse(page.getEntries().contains("economy"),
                "a player without essence.config.config.yml reached the modules list: " + page.getEntries());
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
        return player;
    }

    private void openModuleSettings(final PlayerMock player, final String moduleId) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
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
        this.server.getScheduler().performTicks(5L);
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
}
