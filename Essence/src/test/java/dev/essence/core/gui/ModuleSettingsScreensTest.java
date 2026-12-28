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
import java.io.IOException;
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
 * Pins the right-click settings screens for the claims and HUD modules: each edit goes through the validated config
 * editor, a bad answer is refused before the file is touched, and a file the editor cannot read is reported without
 * changing what the plugin serves.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleSettingsScreensTest {

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;
    private byte[] shippedHud;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("settingsWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.shippedHud = this.readBytes(new File(this.ess.getDataFolder(), "hud.yml"));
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
    public void resetFiles() throws Exception {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(this.configFile());
        for (final CoreModule module : CoreModule.values()) {
            config.set("modules." + module.id() + ".enabled", Boolean.TRUE);
        }
        config.set("claims.max-area", 10000);
        config.set("claims.price-per-block", 1);
        config.save(this.configFile());
        this.writeBytes(new File(this.ess.getDataFolder(), "hud.yml"), this.shippedHud);
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.ess.getHud().reloadConfig();
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void claimsSettingsEditMaxAreaAndPricePerBlock() {
        final PlayerMock player = this.editor("ClaimEditor");
        this.openModuleScreen(player, "claims");
        final MenuHolder page = this.holder(player);
        assertTrue(page.getEntries().contains("claims.max-area")
                        && page.getEntries().contains("claims.price-per-block"),
                "the claims screen does not list both settings: " + page.getEntries());

        this.clickEntry(player, "claims.max-area");
        this.answer(player, "250");
        this.server.getScheduler().performTicks(4L);
        assertEquals(250L, this.ess.getClaims().maxArea(),
                "the max-area prompt did not reach config.yml: " + this.messages(player));

        this.clickEntry(player, "claims.price-per-block");
        this.answer(player, "2.5");
        this.server.getScheduler().performTicks(4L);
        assertEquals(0, new BigDecimal("2.5").compareTo(this.ess.getClaims().pricePerBlock()),
                "the price-per-block prompt did not reach config.yml: " + this.messages(player));
        assertTrue(this.readText(this.configFile()).contains("max-area: 250"),
                "config.yml does not hold the new max area");
    }

    @Test
    public void hudSettingsToggleSectionsAndRefreshSeconds() {
        final PlayerMock player = this.editor("HudEditor");
        this.openModuleScreen(player, "hud");
        final MenuHolder page = this.holder(player);
        assertTrue(page.getEntries().contains("refresh-seconds")
                        && page.getEntries().contains("scoreboard-enabled")
                        && page.getEntries().contains("bossbar.enabled")
                        && page.getEntries().contains("tablist.enabled"),
                "the HUD screen does not list every setting: " + page.getEntries());

        this.clickEntry(player, "scoreboard-enabled");
        this.answer(player, "false");
        this.server.getScheduler().performTicks(4L);
        assertFalse(this.ess.getHud().scoreboardsEnabled(),
                "the scoreboard setting did not reach hud.yml: " + this.messages(player));

        this.clickEntry(player, "bossbar.enabled");
        this.answer(player, "false");
        this.server.getScheduler().performTicks(4L);
        assertFalse(this.ess.getHud().bossBarEnabled(),
                "the boss bar setting did not reach hud.yml: " + this.messages(player));

        this.clickEntry(player, "refresh-seconds");
        this.answer(player, "5");
        this.server.getScheduler().performTicks(4L);
        assertEquals(100, this.ess.getHud().updateTicks(),
                "the refresh prompt did not write update-ticks: " + this.messages(player));
        final String file = this.readText(new File(this.ess.getDataFolder(), "hud.yml"));
        assertTrue(file.contains("scoreboard-enabled: false"), "hud.yml does not hold the scoreboard toggle: " + file);
        assertTrue(file.contains("update-ticks: 100"), "hud.yml does not hold the refresh: " + file);
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotOpenTheSettingsScreen() {
        final PlayerMock player = this.server.addPlayer("PlainEditor" + ++this.serial);
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, "hud");
        assertEquals(MenuHolder.Type.MODULES, this.holder(player).getType(),
                "a player without essence.config.hud.yml left the modules screen through the hud entry");
        assertTrue(this.messages(player).contains("permission"),
                "the refusal should name the permission node");
    }

    @Test
    public void anInvalidAnswerIsRefusedBeforeTheFileIsTouched() {
        final PlayerMock player = this.editor("BadAnswerEditor");
        this.openModuleScreen(player, "claims");
        this.clickEntry(player, "claims.max-area");
        this.answer(player, "0");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"), "an invalid max area must say nothing changed: " + said);
        assertEquals(10000L, this.ess.getClaims().maxArea(),
                "an invalid answer still changed the served max area");

        this.openModuleScreen(player, "hud");
        this.clickEntry(player, "refresh-seconds");
        this.answer(player, "soon");
        final String hudSaid = this.messages(player);
        assertTrue(hudSaid.contains("Nothing was changed"),
                "an invalid refresh must say nothing changed: " + hudSaid);
        assertEquals(20, this.ess.getHud().updateTicks(),
                "an invalid answer still changed the HUD refresh interval");
    }

    @Test
    public void aBrokenHudFileRefusesTheEditAndLeavesTheSettingAlone() throws Exception {
        final PlayerMock player = this.editor("BrokenFileEditor");
        this.writeFile(new File(this.ess.getDataFolder(), "hud.yml"), "scoreboard-enabled: [\n");
        this.openModuleScreen(player, "hud");
        this.clickEntry(player, "scoreboard-enabled");
        this.answer(player, "false");
        this.server.getScheduler().performTicks(2L);
        final String said = this.messages(player);
        assertTrue(said.contains("hud.yml") && said.contains("not reloaded"),
                "a broken hud.yml must be reported when the screen tries to open it: " + said);
        assertTrue(this.ess.getHud().scoreboardsEnabled(),
                "a refused open still changed the served HUD setting");
    }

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
        attachment.setPermission("essence.config.hud.yml", true);
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
        assertEquals(MenuHolder.Type.MODULE_SETTINGS, this.holder(player).getType(),
                "right-clicking " + moduleId + " did not open its settings screen");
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

    private byte[] readBytes(final File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read " + file, ex);
        }
    }

    private void writeBytes(final File file, final byte[] bytes) {
        try {
            Files.write(file.toPath(), bytes);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file, ex);
        }
    }

    private void writeFile(final File file, final String content) {
        this.writeBytes(file, content.getBytes(StandardCharsets.UTF_8));
    }

    private String readText(final File file) {
        return new String(this.readBytes(file), StandardCharsets.UTF_8);
    }
}
