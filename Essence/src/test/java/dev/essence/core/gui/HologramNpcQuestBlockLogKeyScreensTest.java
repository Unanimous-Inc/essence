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
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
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
 * Pins the key screens of the holograms, npcs, quests and blocklog modules on the modules screen: a typed value reaches
 * the store the plugin is running on, an out-of-range answer is refused before the file is touched, a player without
 * the config node cannot reach the screen, and a module switched off still has its keys editable.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HologramNpcQuestBlockLogKeyScreensTest {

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
            this.shippedConfig = Files.readAllBytes(this.configFile().toPath());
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
        final File file = this.configFile();
        Files.write(file.toPath(), this.shippedConfig);
        file.setWritable(true);
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theHologramScreenEditsTheSpacingLinesAndRefresh() {
        final PlayerMock player = this.editor("HologramSettings");
        this.openModuleScreen(player, "holograms", "holograms.max-lines");

        this.clickEntry(player, "holograms.max-lines");
        this.answer(player, "12");
        assertEquals(12, this.ess.getHolograms().maxLines(),
                "the max lines typed into the holograms screen did not reach the store: " + this.messages(player));

        this.clickEntry(player, "holograms.line-spacing");
        this.answer(player, "0.4");
        assertEquals(0.4D, this.ess.getHolograms().lineSpacing(), 0.0001D,
                "the line spacing typed into the holograms screen did not reach the store: "
                        + this.messages(player));

        this.clickEntry(player, "holograms.refresh-seconds");
        this.answer(player, "10");
        assertEquals(10, this.configInt("holograms.refresh-seconds"),
                "the refresh typed into the holograms screen did not reach the live config: "
                        + this.messages(player));
    }

    @Test
    public void theNpcScreenEditsTheDefaultTypeAndCooldown() {
        final PlayerMock player = this.editor("NpcSettings");
        this.openModuleScreen(player, "npcs", "npcs.default-type");

        this.clickEntry(player, "npcs.default-type");
        this.answer(player, "ZOMBIE");
        assertEquals(EntityType.ZOMBIE, this.ess.getNpcs().defaultType(),
                "the default type typed into the npcs screen did not reach the store: " + this.messages(player));

        this.clickEntry(player, "npcs.click-cooldown-ms");
        this.answer(player, "1200");
        assertEquals(1200, this.configInt("npcs.click-cooldown-ms"),
                "the cooldown typed into the npcs screen did not reach the live config: " + this.messages(player));
    }

    @Test
    public void theQuestsScreenEditsAnnounceAchievements() {
        final PlayerMock player = this.editor("QuestSettings");
        this.openModuleScreen(player, "quests", "quests.announce-achievements");

        this.clickEntry(player, "quests.announce-achievements");
        this.answer(player, "false");
        assertFalse(this.ess.getQuests().announceAchievements(),
                "announce-achievements typed into the quests screen was not served as false: "
                        + this.messages(player));
    }

    @Test
    public void theBlockLogScreenEditsTheLogLimits() {
        final PlayerMock player = this.editor("BlockLogSettings");
        this.openModuleScreen(player, "blocklog", "blocklog.max-entries");

        this.clickEntry(player, "blocklog.max-entries");
        this.answer(player, "500");
        assertEquals(500, this.ess.getBlockLog().maxEntries(),
                "the max entries typed into the blocklog screen did not reach the store: "
                        + this.messages(player));

        this.clickEntry(player, "blocklog.lookup-limit");
        this.answer(player, "30");
        assertEquals(30, this.ess.getBlockLog().lookupLimit(),
                "the lookup limit typed into the blocklog screen did not reach the store: "
                        + this.messages(player));

        this.clickEntry(player, "blocklog.retention-hours");
        this.answer(player, "24");
        assertEquals(24, this.ess.getBlockLog().retentionHours(),
                "the retention typed into the blocklog screen did not reach the store: "
                        + this.messages(player));

        this.clickEntry(player, "blocklog.confirm-seconds");
        this.answer(player, "90");
        assertEquals(90, this.ess.getBlockLog().confirmSeconds(),
                "the confirm window typed into the blocklog screen did not reach the store: "
                        + this.messages(player));
    }

    @Test
    public void anOutOfRangeAnswerIsRefusedBeforeTheFileIsTouched() throws Exception {
        final PlayerMock player = this.editor("RefusedModuleSettings");
        final byte[] before = Files.readAllBytes(this.configFile().toPath());

        this.openModuleScreen(player, "holograms", "holograms.max-lines");
        this.clickEntry(player, "holograms.max-lines");
        this.answer(player, "0");
        String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("max lines"),
                "a zero max lines on the holograms screen must be refused: " + said);
        assertFalse(this.menus.handleChat(player, "12"), "a refused answer still left a prompt open");

        this.clickEntry(player, "holograms.line-spacing");
        this.answer(player, "50");
        said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("line spacing"),
                "an out-of-range line spacing on the holograms screen must be refused: " + said);

        this.openModuleScreen(player, "npcs", "npcs.default-type");
        this.clickEntry(player, "npcs.default-type");
        this.answer(player, "NOT_A_MOB");
        said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("spawnable entity type"),
                "a non-spawnable default type on the npcs screen must be refused: " + said);

        this.clickEntry(player, "npcs.click-cooldown-ms");
        this.answer(player, "-1");
        said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("milliseconds"),
                "a negative click cooldown on the npcs screen must be refused: " + said);

        this.openModuleScreen(player, "quests", "quests.announce-achievements");
        this.clickEntry(player, "quests.announce-achievements");
        this.answer(player, "maybe");
        said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("true or false"),
                "a non-boolean answer on the quests screen must be refused: " + said);
        assertTrue(this.ess.getQuests().announceAchievements(),
                "a refused answer on the quests screen still changed the setting");

        this.openModuleScreen(player, "blocklog", "blocklog.max-entries");
        this.clickEntry(player, "blocklog.max-entries");
        this.answer(player, "0");
        said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("max entries"),
                "a zero max entries on the blocklog screen must be refused: " + said);

        this.clickEntry(player, "blocklog.lookup-limit");
        this.answer(player, "500");
        said = this.messages(player);
        assertTrue(said.contains("Nothing was changed") && said.contains("lookup limit"),
                "a lookup limit above 100 on the blocklog screen must be refused: " + said);

        assertEquals(new String(before, java.nio.charset.StandardCharsets.UTF_8),
                new String(Files.readAllBytes(this.configFile().toPath()), java.nio.charset.StandardCharsets.UTF_8),
                "a refused answer still changed config.yml");
    }

    @Test
    public void aPlayerWithoutTheConfigNodeCannotReachTheKeyScreens() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.hologram.admin", true);
        attachment.setPermission("essence.npc.admin", true);

        this.menus.open(plain, MenuHolder.Type.HOLOGRAMS, 0);
        this.clickEntry(plain, ".settings");
        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains(".settings"),
                "a player without the config node left the holograms screen through its settings row: "
                        + page.getEntries());
        final String refused = this.messages(plain);
        assertTrue(refused.contains("essence.config.config.yml"),
                "the refusal should name the file's config node: " + refused);

        this.menus.open(plain, MenuHolder.Type.NPCS, 0);
        this.clickEntry(plain, ".settings");
        final MenuHolder npcPage = this.holder(plain);
        assertTrue(npcPage.getEntries().contains(".settings"),
                "a player without the config node left the NPC screen through its settings row: "
                        + npcPage.getEntries());
        final String npcRefused = this.messages(plain);
        assertTrue(npcRefused.contains("essence.config.config.yml"),
                "the refusal should name the file's config node: " + npcRefused);
    }

    @Test
    public void theKeyScreensStillEditWhileTheirModuleIsOff() throws Exception {
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(this.configFile());
        config.set("modules.holograms.enabled", Boolean.FALSE);
        config.set("modules.npcs.enabled", Boolean.FALSE);
        config.set("modules.quests.enabled", Boolean.FALSE);
        config.set("modules.blocklog.enabled", Boolean.FALSE);
        config.save(this.configFile());
        this.ess.getConfigReload().reload(Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        for (final String moduleId : Arrays.asList("holograms", "npcs", "quests", "blocklog")) {
            assertFalse(this.ess.getModules().isEnabled(moduleId),
                    "the module was not switched off for the case: " + moduleId);
        }

        final PlayerMock player = this.editor("OffModuleSettings");
        this.openModuleScreen(player, "holograms", "holograms.max-lines");
        this.clickEntry(player, "holograms.max-lines");
        this.answer(player, "7");
        assertEquals(7, this.ess.getHolograms().maxLines(),
                "the holograms screen refused an edit while the module was off: " + this.messages(player));

        this.openModuleScreen(player, "blocklog", "blocklog.max-entries");
        this.clickEntry(player, "blocklog.max-entries");
        this.answer(player, "400");
        assertEquals(400, this.ess.getBlockLog().maxEntries(),
                "the blocklog screen refused an edit while the module was off: " + this.messages(player));
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private int configInt(final String path) {
        return ((dev.essence.core.Settings) this.ess.getSettings()).getConfig().getInt(path, -1);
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
        attachment.setPermission("essence.hologram.admin", true);
        attachment.setPermission("essence.npc.admin", true);
        return player;
    }

    private void openModuleScreen(final PlayerMock player, final String moduleId, final String expectedKey) {
        this.menus.open(player, MenuHolder.Type.MAIN, 0);
        this.clickEntry(player, "modules");
        this.rightClickEntry(player, moduleId);
        if ("holograms".equals(moduleId) || "npcs".equals(moduleId)) {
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
