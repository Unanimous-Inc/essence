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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the right-click settings screens of the market, auction-house and chest-shops modules: the modules screen
 * offers each of them, the screen lists that module's keys with their current values, a new value reaches the store
 * the plugin is running on, a value the config reader refuses never reaches the file and the admin is told why, and
 * a player without the config node cannot open the screen at all.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleConfigSettingsMenuTest {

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
    public void theMarketScreenOpensOnARightClickAndAChangeReachesTheRunningStore() {
        final PlayerMock player = this.editor("MarketSettings");
        this.openModuleScreen(player, "market", "market.tax-percent");

        this.clickEntry(player, "market.tax-percent");
        this.answer(player, "7.5");

        assertEquals(7.5D, this.ess.getMarket().taxPercent(), 0.0001D,
                "a change typed into the market screen did not reach the running market: " + this.messages(player));
        this.openModuleScreen(player, "market", "market.buy-cooldown-seconds");
        this.clickEntry(player, "market.buy-cooldown-seconds");
        this.answer(player, "12");
        assertEquals(12, this.ess.getMarket().buyCooldownSeconds(),
                "the cooldown setting was not written from the screen: " + this.messages(player));
    }

    @Test
    public void theAuctionHouseAndChestShopScreensEditTheirOwnKeys() {
        final PlayerMock player = this.editor("AuctionSettings");
        this.openModuleScreen(player, "auction-house", "auction-house.listing-fee-percent");
        this.clickEntry(player, "auction-house.listing-fee-percent");
        this.answer(player, "1.5");
        assertEquals(1.5D, this.ess.getAuctionHouse().listingFeePercent(), 0.0001D,
                "the auction-house fee was not written from its screen: " + this.messages(player));

        this.openModuleScreen(player, "chest-shops", "chest-shops.tax-percent");
        this.clickEntry(player, "chest-shops.tax-percent");
        this.answer(player, "2.5");
        assertEquals(2.5D, this.ess.getChestShops().taxPercent(), 0.0001D,
                "the chest-shop tax was not written from its screen: " + this.messages(player));
    }

    @Test
    public void aValueTheStoreRefusesIsNeverWrittenAndTheAdminIsToldWhy() throws Exception {
        final PlayerMock player = this.editor("RefusedSettings");
        this.openModuleScreen(player, "market", "market.tax-percent");
        final byte[] original = Files.readAllBytes(configFile().toPath());

        this.clickEntry(player, "market.tax-percent");
        this.answer(player, "half");

        final String said = this.messages(player);
        assertTrue(said.contains("tax-percent") && said.contains("a percent from 0 to 100"),
                "the refusal has to be the config reader's own reason: " + said);
        assertArrayEquals(original, Files.readAllBytes(configFile().toPath()),
                "a refused value reached config.yml, so the check did not run before the write");
        assertEquals(5.0D, this.ess.getMarket().taxPercent(), 0.0001D,
                "a refused write still changed the tax the market runs on");
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotOpenTheModuleSettings() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        this.menus.open(plain, MenuHolder.Type.MAIN, 0);
        this.clickEntry(plain, "modules");
        this.rightClickEntry(plain, "market");
        final MenuHolder page = this.holder(plain);
        assertTrue(page.getType() == MenuHolder.Type.MAIN,
                "the modules screen opened without the config node: " + page.getType());
        final String said = this.messages(plain);
        assertTrue(said.contains("essence.config.config.yml"),
                "the refusal should name the config node: " + said);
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
}
