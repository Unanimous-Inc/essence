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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the right-click key screens of the crates, enchants, items, death and cmdstats modules on the same menu the
 * channels and events screens use: a typed value reaches the live config, the death screen names the per-world flags
 * the config holds, the cmdstats excluded list is shown read-only, a refused write leaves the file alone and says so,
 * and a player without the config node cannot open the screen.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleConfigKeyScreensTest {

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
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theCratesScreenEditsTheAnimationTicks() {
        final PlayerMock player = this.editor("CratesSettings");
        this.openModuleScreen(player, "crates", "crates.animation.ticks");

        this.clickEntry(player, "crates.animation.ticks");
        this.answer(player, "40");

        assertEquals(40, this.configInt("crates.animation.ticks"),
                "the ticks typed into the crates screen did not reach the live config: " + this.messages(player));
    }

    @Test
    public void theEnchantsAndItemsScreensListTheirKeysAndEditThem() {
        final PlayerMock player = this.editor("EnchantsSettings");
        this.openModuleScreen(player, "enchants", "enchants.max-level-cap");
        this.clickEntry(player, "enchants.max-level-cap");
        this.answer(player, "5");
        assertEquals(5, this.configInt("enchants.max-level-cap"),
                "the cap typed into the enchants screen did not reach the live config: " + this.messages(player));

        this.openModuleScreen(player, "items", "item-factory.max-templates");
        this.clickEntry(player, "item-factory.max-templates");
        this.answer(player, "250");
        assertEquals(250, this.configInt("item-factory.max-templates"),
                "the limit typed into the items screen did not reach the live config: " + this.messages(player));
    }

    @Test
    public void theDeathScreenCarriesThePerWorldFlagsFromConfig() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("death.worlds.settingsWorld.keep-xp", Boolean.TRUE);
        config.save(file);
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        assertTrue(((Settings) this.ess.getSettings()).getConfig().getBoolean("death.worlds.settingsWorld.keep-xp", false),
                "the per-world flag written into config.yml was not served as true");

        final PlayerMock player = this.editor("DeathSettings");
        this.openModuleScreen(player, "death", "death.keep-xp");
        this.clickEntry(player, "death.worlds.settingsWorld.keep-xp");
        this.answer(player, "false");

        assertFalse(((Settings) this.ess.getSettings()).getConfig().getBoolean("death.worlds.settingsWorld.keep-xp", true),
                "the per-world flag typed into the death screen was not served as false: " + this.messages(player));
    }

    @Test
    public void theCmdstatsExcludedListIsShownReadOnly() {
        final PlayerMock player = this.editor("CmdStatsSettings");
        this.openModuleScreen(player, "cmdstats", "cmdstats.excluded");

        this.clickEntry(player, "cmdstats.excluded");

        final String said = this.messages(player);
        assertTrue(said.contains("read only") && said.contains("config.yml"),
                "the excluded list row did not say it is edited in config.yml: " + said);
        assertFalse(this.menus.handleChat(player, "other"),
                "clicking the read-only excluded list still left a prompt open");
        final Object excluded = ((Settings) this.ess.getSettings()).getConfig().get("cmdstats.excluded");
        assertNotNull(excluded, "the excluded list vanished after a read-only click");
    }

    @Test
    public void aRefusedWriteLeavesTheSettingAloneAndSaysSo() throws Exception {
        final PlayerMock player = this.editor("RefusedConfigSettings");
        this.openModuleScreen(player, "items", "item-factory.max-templates");
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        assertTrue(file.setWritable(false), "could not make config.yml read-only for the refusal case");
        try {
            this.clickEntry(player, "item-factory.max-templates");
            this.answer(player, "50");
            this.server.getScheduler().performTicks(2L);

            final String said = this.messages(player);
            assertTrue(said.contains("Not saved"), "a refused write has to tell the admin nothing was saved: " + said);
            assertEquals(100, this.configInt("item-factory.max-templates"),
                    "a refused write still changed item-factory.max-templates");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotOpenTheScreen() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        this.menus.open(plain, MenuHolder.Type.MODULES, 0);
        this.rightClickEntry(plain, "crates");

        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("crates"),
                "a player without the config node left the modules screen through the crates entry: "
                        + page.getEntries());
        final String said = this.messages(plain);
        assertTrue(said.contains("essence.config.config.yml"),
                "the refusal should name the file's config node: " + said);
    }

    private int configInt(final String path) {
        final EssenceConfiguration config = ((Settings) this.ess.getSettings()).getConfig();
        return config.getInt(path, -1);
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
