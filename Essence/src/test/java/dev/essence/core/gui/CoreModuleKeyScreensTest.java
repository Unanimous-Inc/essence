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
import org.bukkit.event.EventPriority;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the key screens of the homes, warps, spawn and kits modules on the shared module settings screen: a typed
 * value reaches the running settings, a home count or listener priority outside its range is refused before the file
 * is touched, a group list is shown read-only, the screen still edits while its module is off, and a player without
 * the config node cannot open it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CoreModuleKeyScreensTest {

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
    public void theHomesScreenEditsTheHomeLimitAndRefusesACountBelowOne() {
        final PlayerMock player = this.editor("HomesSettings");
        this.openModuleScreen(player, "homes", "sethome-multiple.default");

        this.clickEntry(player, "sethome-multiple.default");
        this.answer(player, "5");
        assertEquals(5, this.settings().getHomeLimit("default"),
                "the home limit typed into the homes screen did not reach the running settings: "
                        + this.messages(player));

        this.clickEntry(player, "sethome-multiple.default");
        this.answer(player, "0");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "the homes screen accepted a home limit that is not a count: " + said);
        assertEquals(5, this.settings().getHomeLimit("default"),
                "a refused home limit still changed the running settings");
    }

    @Test
    public void theSpawnScreenEditsTheRespawnFlagsAndRefusesAnUnknownPriority() {
        final PlayerMock player = this.editor("SpawnSettings");
        this.openModuleScreen(player, "spawn", "respawn-at-home");

        this.clickEntry(player, "respawn-at-home");
        this.answer(player, "true");
        assertTrue(this.settings().getRespawnAtHome(),
                "the respawn flag typed into the spawn screen did not reach the running settings: "
                        + this.messages(player));

        this.clickEntry(player, "respawn-listener-priority");
        this.answer(player, "sometimes");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "the spawn screen accepted a listener priority that is not one of the six: " + said);
        assertEquals(EventPriority.HIGH, this.settings().getRespawnPriority(),
                "a refused priority still changed the running respawn priority");

        this.clickEntry(player, "respawn-listener-priority");
        this.answer(player, "highest");
        assertEquals(EventPriority.HIGHEST, this.settings().getRespawnPriority(),
                "the priority typed into the spawn screen did not reach the running settings: "
                        + this.messages(player));
    }

    @Test
    public void theWarpsScreenOpensItsKeysAndEditsPerWarpPermission() {
        final PlayerMock player = this.editor("WarpKeys");
        this.openModuleScreen(player, "warps", "per-warp-permission");

        this.clickEntry(player, "per-warp-permission");
        this.answer(player, "true");
        assertTrue(this.settings().getPerWarpPermission(),
                "the switch typed into the warps key screen did not reach the running settings: "
                        + this.messages(player));
    }

    @Test
    public void theKitsScreenOpensItsKeysAndEditsKitAutoEquip() {
        final PlayerMock player = this.editor("KitKeys");
        this.openModuleScreen(player, "kits", "kit-auto-equip");

        this.clickEntry(player, "kit-auto-equip");
        this.answer(player, "true");
        assertTrue(this.settings().isKitAutoEquip(),
                "the switch typed into the kits key screen did not reach the running settings: "
                        + this.messages(player));
    }

    @Test
    public void aGroupListInSpawnOnJoinIsShownReadOnly() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("spawn-on-join", Arrays.asList("guests"));
        config.save(file);
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);

        final PlayerMock player = this.editor("SpawnListRow");
        this.openModuleScreen(player, "spawn", "spawn-on-join");
        this.clickEntry(player, "spawn-on-join");

        final String said = this.messages(player);
        assertTrue(said.contains("read only") && said.contains("config.yml"),
                "the spawn-on-join list row did not say it is edited in config.yml: " + said);
        assertFalse(this.menus.handleChat(player, "guests"),
                "clicking the read-only spawn-on-join list still left a prompt open");
        final Object groups = this.settings().getConfig().get("spawn-on-join");
        assertNotNull(groups, "the spawn-on-join group list vanished after a read-only click");
    }

    @Test
    public void theHomesScreenStillEditsWhileTheModuleIsOff() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.homes.enabled", Boolean.FALSE);
        config.save(file);
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        assertFalse(this.ess.getModules().isEnabled("homes"), "the fixture did not switch the homes module off");

        final PlayerMock player = this.editor("HomesOff");
        this.openModuleScreen(player, "homes", "confirm-home-overwrite");
        this.clickEntry(player, "confirm-home-overwrite");
        this.answer(player, "true");
        assertTrue(this.settings().isConfirmHomeOverwrite(),
                "a switched-off homes module could not have its setting edited: " + this.messages(player));
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotOpenTheScreen() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        this.menus.open(plain, MenuHolder.Type.MODULES, 0);
        this.rightClickEntry(plain, "homes");

        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("homes"),
                "a player without the config node left the modules screen through the homes entry: "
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
        attachment.setPermission("essence.createkit", true);
        attachment.setPermission("essence.setwarp", true);
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId, final String expectedKey) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
        if ("kits".equals(moduleId) || "warps".equals(moduleId)) {
            this.clickEntry(player, ".settings");
        }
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
