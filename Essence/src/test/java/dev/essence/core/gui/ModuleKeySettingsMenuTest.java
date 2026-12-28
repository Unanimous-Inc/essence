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
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the right-click key screens of the channels, timedranks, events, perworld and pvp modules: a right-click on
 * the module opens the screen, a value typed there reaches the store the plugin is running on, a write the file
 * refuses leaves the file and the store alone and tells the admin nothing was saved, and a player without the file's
 * config node cannot open the screen at all.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleKeySettingsMenuTest {

    private static final List<String> FILES = Arrays.asList("config.yml", "events.yml", "perworld.yml", "pvp.yml");

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;
    private final List<byte[]> shipped = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("settingsWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.menus = this.ess.getMenus();
        this.stubMetrics();
        for (final String file : FILES) {
            try {
                this.shipped.add(Files.readAllBytes(new File(this.ess.getDataFolder(), file).toPath()));
            } catch (final IOException ex) {
                throw new AssertionError("could not read " + file, ex);
            }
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
    public void restoreTheShippedFiles() {
        try {
            for (int index = 0; index < FILES.size(); index++) {
                final File file = new File(this.ess.getDataFolder(), FILES.get(index));
                if (file.isDirectory()) {
                    Files.delete(file.toPath());
                }
                Files.write(file.toPath(), this.shipped.get(index));
                file.setWritable(true);
            }
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped files", ex);
        }
        this.ess.getConfigReload().reload(FILES, results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theChannelsScreenEditsAChannelFormatAndCooldown() {
        final PlayerMock player = this.editor("ChannelSettings");
        this.openModuleScreen(player, "channels", "chat.channels.local.cooldown-seconds");

        this.clickEntry(player, "chat.channels.local.cooldown-seconds");
        this.answer(player, "7");
        assertEquals(7000L, this.ess.getChannels().get("local").getCooldownMillis(),
                "the cooldown typed into the channels screen did not reach the running channel: "
                        + this.messages(player));

        this.clickEntry(player, "chat.channels.local.format");
        this.answer(player, "&7[L] {DISPLAYNAME}: {MESSAGE}");
        assertEquals("&7[L] {DISPLAYNAME}: {MESSAGE}", this.ess.getChannels().get("local").getFormat(),
                "the format typed into the channels screen did not reach the running channel: "
                        + this.messages(player));
    }

    @Test
    public void theTimedRanksScreenEditsTheDefaultDuration() {
        final PlayerMock player = this.editor("TimedRankSettings");
        this.openModuleScreen(player, "timedranks", "timedranks.default-duration-hours");

        this.clickEntry(player, "timedranks.default-duration-hours");
        this.answer(player, "48");

        assertEquals(48L, this.ess.getTimedRanks().defaultDurationHours(),
                "the default duration typed into the timedranks screen did not reach the store: "
                        + this.messages(player));
    }

    @Test
    public void theEventsScreenEditsTheIntervalAndChance() {
        final PlayerMock player = this.editor("EventSettings");
        this.openModuleScreen(player, "events", "settings.interval-seconds");

        this.clickEntry(player, "settings.interval-seconds");
        this.answer(player, "120");
        assertEquals(120, this.ess.getEvents().getIntervalSeconds(),
                "the interval typed into the events screen did not reach the running store: "
                        + this.messages(player));

        this.clickEntry(player, "settings.chance-percent");
        this.answer(player, "40");
        assertEquals(40, this.ess.getEvents().getChancePercent(),
                "the chance typed into the events screen did not reach the running store: "
                        + this.messages(player));
    }

    @Test
    public void thePerworldScreenEditsTheJoinAndRespawnSwitches() {
        final PlayerMock player = this.editor("PerWorldSettings");
        this.openModuleScreen(player, "perworld", "spawn-on-join");

        this.clickEntry(player, "spawn-on-join");
        this.answer(player, "false");
        assertFalse(this.ess.getWorldSpawns().isSpawnOnJoin(),
                "spawn-on-join typed into the perworld screen was not served as false: " + this.messages(player));

        this.clickEntry(player, "spawn-on-respawn");
        this.answer(player, "false");
        assertFalse(this.ess.getWorldSpawns().isSpawnOnRespawn(),
                "spawn-on-respawn typed into the perworld screen was not served as false: "
                        + this.messages(player));
    }

    @Test
    public void thePvpScreenEditsTheDefaultState() {
        final PlayerMock player = this.editor("PvpSettings");
        this.openModuleScreen(player, "pvp", "default");

        this.clickEntry(player, "default");
        this.answer(player, "false");

        assertFalse(this.ess.getPvp().isAllowed("settingsWorld"),
                "default set to false on the pvp screen was not served by the store: " + this.messages(player));
    }

    @Test
    public void thePvpScreenEditsAWorldOverride() throws Exception {
        final File file = new File(this.ess.getDataFolder(), "pvp.yml");
        final String body = new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        Files.write(file.toPath(), body.replace("worlds: {}", "worlds:\n  settingsWorld: true\n")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("pvp.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        assertTrue(this.ess.getPvp().isAllowed("settingsWorld"),
                "the world override written into pvp.yml was not served as true");

        final PlayerMock player = this.editor("PvpWorldSettings");
        this.openModuleScreen(player, "pvp", "worlds.settingsWorld");
        this.clickEntry(player, "worlds.settingsWorld");
        this.answer(player, "false");

        assertFalse(this.ess.getPvp().isAllowed("settingsWorld"),
                "the world override typed into the pvp screen was not served as false: " + this.messages(player));
    }

    @Test
    public void theTaxingScreenEditsTheInterval() {
        final PlayerMock player = this.editor("TaxSettings");
        this.openModuleScreen(player, "taxing", "taxing.interval-seconds");

        this.clickEntry(player, "taxing.interval-seconds");
        this.answer(player, "600");

        assertEquals(600L, this.ess.getTaxing().intervalSeconds(),
                "the interval typed into the taxing screen did not reach the store: " + this.messages(player));
    }

    @Test
    public void aRefusedWriteLeavesTheFileAndTheStoreAloneAndSaysSo() throws Exception {
        final PlayerMock player = this.editor("RefusedKeySettings");
        this.openModuleScreen(player, "pvp", "default");
        final File file = new File(this.ess.getDataFolder(), "pvp.yml");
        final byte[] original = Files.readAllBytes(file.toPath());
        assertTrue(file.setWritable(false), "could not make pvp.yml read-only for the refusal case");
        try {
            this.clickEntry(player, "default");
            this.answer(player, "false");
            this.server.getScheduler().performTicks(2L);

            final String said = this.messages(player);
            assertTrue(said.contains("Not saved"), "a refused write has to tell the admin nothing was saved: " + said);
            assertEquals(new String(original, java.nio.charset.StandardCharsets.UTF_8),
                    new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8),
                    "a refused write still changed pvp.yml");
            assertTrue(this.ess.getPvp().isAllowed("settingsWorld"),
                    "a refused write still changed the default PvP state the store serves");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void aPlayerWithoutTheFileConfigNodeCannotOpenTheKeyScreen() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        this.menus.open(plain, MenuHolder.Type.MAIN, 0);
        this.clickEntry(plain, "modules");
        this.rightClickEntry(plain, "pvp");

        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("pvp"),
                "a player without the config node left the modules screen through the pvp entry: "
                        + page.getEntries());
        final String said = this.messages(plain);
        assertTrue(said.contains("essence.config.pvp.yml"),
                "the refusal should name the file's config node: " + said);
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
        attachment.setPermission("essence.config.events.yml", true);
        attachment.setPermission("essence.config.perworld.yml", true);
        attachment.setPermission("essence.config.pvp.yml", true);
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId, final String expectedKey) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        final MenuHolder modules = this.holder(player);
        final int index = modules.getEntries().indexOf(moduleId);
        assertTrue(index >= 0, "the modules screen does not list " + moduleId);
        if (index >= MenuHolder.PAGE_SIZE) {
            this.menus.open(player, MenuHolder.Type.MODULES, index / MenuHolder.PAGE_SIZE, null, null,
                    MenuHolder.Type.MAIN);
        }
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
        MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        final int page = index / MenuHolder.PAGE_SIZE;
        if (holder.getPage() != page) {
            this.menus.open(player, holder.getType(), page, holder.getTarget(), holder.getCategory(),
                    holder.getParent());
            holder = this.holder(player);
        }
        this.menus.handleClick(player, holder, index % MenuHolder.PAGE_SIZE, click);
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
