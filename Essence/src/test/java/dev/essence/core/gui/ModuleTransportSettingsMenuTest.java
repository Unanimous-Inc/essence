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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the right-click key screens of the teleport, random-teleport, backup and worlds modules: each screen lists the
 * module's live keys, a typed value reaches the store, an out-of-range value is refused before the draft, a list row
 * stays read-only, and a player without the file's config node cannot open the screen.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModuleTransportSettingsMenuTest {

    private static final List<String> FILES = Arrays.asList("config.yml", "tpr.yml");

    private static final String WORLDS_BODY = String.join("\n",
            "default-world: settingsWorld",
            "worlds:",
            "  settingsWorld:",
            "    type: NORMAL",
            "    settings:",
            "      view-distance: 10",
            "      difficulty: NORMAL",
            "      pvp: true",
            "");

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
                Files.write(file.toPath(), this.shipped.get(index));
                file.setWritable(true);
            }
            final File worlds = new File(this.ess.getDataFolder(), "worlds.yml");
            Files.write(worlds.toPath(), WORLDS_BODY.getBytes(StandardCharsets.UTF_8));
            worlds.setWritable(true);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore the shipped files", ex);
        }
        final List<String> reload = Arrays.asList("config.yml", "tpr.yml", "worlds.yml");
        this.ess.getConfigReload().reload(reload, results -> { });
        this.server.getScheduler().performTicks(3L);
    }

    @Test
    public void theTeleportScreenEditsTheCooldownAndDelay() {
        final PlayerMock player = this.editor("TeleportSettings");
        this.openModuleScreen(player, "teleport", "teleport-cooldown");

        this.clickEntry(player, "teleport-cooldown");
        this.answer(player, "30");
        assertEquals(30.0D, this.ess.getSettings().getTeleportCooldown(), 0.0001D,
                "the cooldown typed into the teleport screen did not reach the settings: " + this.messages(player));

        this.clickEntry(player, "teleport-delay");
        this.answer(player, "2");
        assertEquals(2.0D, this.ess.getSettings().getTeleportDelay(), 0.0001D,
                "the delay typed into the teleport screen did not reach the settings: " + this.messages(player));
    }

    @Test
    public void anOutOfRangeTeleportTimeIsRefusedBeforeTheFileIsTouched() throws Exception {
        final PlayerMock player = this.editor("TeleportRefusal");
        this.openModuleScreen(player, "teleport", "teleport-cooldown");
        final byte[] original = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());

        this.clickEntry(player, "teleport-cooldown");
        this.answer(player, "99999");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "an out-of-range cooldown has to tell the admin nothing was changed: " + said);
        assertEquals(0.0D, this.ess.getSettings().getTeleportCooldown(), 0.0001D,
                "an out-of-range cooldown reached the running settings");
        assertEquals(new String(original, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath()),
                        StandardCharsets.UTF_8), "an out-of-range cooldown reached config.yml");
    }

    @Test
    public void theBackupScreenEditsTheIntervalAndAlwaysRun() {
        final PlayerMock player = this.editor("BackupSettings");
        this.openModuleScreen(player, "backup", "backup.interval");

        this.clickEntry(player, "backup.interval");
        this.answer(player, "45");
        assertEquals(45L, this.ess.getSettings().getBackupInterval(),
                "the interval typed into the backup screen did not reach the settings: " + this.messages(player));

        this.clickEntry(player, "backup.always-run");
        this.answer(player, "true");
        assertTrue(this.ess.getSettings().isAlwaysRunBackup(),
                "always-run typed into the backup screen was not served as true: " + this.messages(player));
    }

    @Test
    public void aZeroBackupIntervalIsRefused() {
        final PlayerMock player = this.editor("BackupRefusal");
        this.openModuleScreen(player, "backup", "backup.interval");

        this.clickEntry(player, "backup.interval");
        this.answer(player, "0");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a zero backup interval has to tell the admin nothing was changed: " + said);
        assertEquals(30L, this.ess.getSettings().getBackupInterval(),
                "a zero interval reached the running settings");
    }

    @Test
    public void theRandomTeleportScreenEditsTheDefaultLocation() {
        final PlayerMock player = this.editor("RandomTeleportSettings");
        this.openModuleScreen(player, "random-teleport", "default-location");

        this.clickEntry(player, "default-location");
        this.answer(player, "world_nether");

        assertEquals("world_nether", this.ess.getRandomTeleport().getDefaultLocation(),
                "the location typed into the random-teleport screen did not reach the store: "
                        + this.messages(player));
    }

    @Test
    public void anEmptyDefaultLocationIsRefused() {
        final PlayerMock player = this.editor("RandomTeleportRefusal");
        this.openModuleScreen(player, "random-teleport", "default-location");

        this.clickEntry(player, "default-location");
        this.answer(player, " ");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "an empty default location has to tell the admin nothing was changed: " + said);
        assertEquals("{world}", this.ess.getRandomTeleport().getDefaultLocation(),
                "an empty location reached the running random teleport store");
    }

    @Test
    public void theExcludedBiomesListIsReadOnlyOnTheRandomTeleportScreen() throws Exception {
        final PlayerMock player = this.editor("RandomTeleportList");
        this.openModuleScreen(player, "random-teleport", "excluded-biomes");
        final byte[] original = Files.readAllBytes(new File(this.ess.getDataFolder(), "tpr.yml").toPath());

        this.clickEntry(player, "excluded-biomes");

        final String said = this.messages(player);
        assertTrue(said.contains("read only"),
                "clicking the biome list has to say it is read only here: " + said);
        assertEquals(new String(original, StandardCharsets.UTF_8),
                new String(Files.readAllBytes(new File(this.ess.getDataFolder(), "tpr.yml").toPath()),
                        StandardCharsets.UTF_8), "the read-only click changed tpr.yml");
    }

    @Test
    public void theWorldsScreenEditsTheViewDistanceAndRefusesAnOutOfRangeOne() {
        final PlayerMock player = this.editor("WorldsSettings");
        this.openModuleScreen(player, "worlds", "worlds.settingsWorld.settings.view-distance");

        this.clickEntry(player, "worlds.settingsWorld.settings.view-distance");
        this.answer(player, "12");
        assertEquals(12, this.ess.getWorlds().getEntry("settingsWorld").settings().viewDistance(),
                "the view distance typed into the worlds screen did not reach the store: "
                        + this.messages(player));

        this.clickEntry(player, "worlds.settingsWorld.settings.view-distance");
        this.answer(player, "100");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "an out-of-range view distance has to tell the admin nothing was changed: " + said);
        assertEquals(12, this.ess.getWorlds().getEntry("settingsWorld").settings().viewDistance(),
                "an out-of-range view distance reached the running store");
    }

    @Test
    public void theWorldsScreenEditsTheDifficultyAndRefusesAnUnknownOne() {
        final PlayerMock player = this.editor("WorldsDifficulty");
        this.openModuleScreen(player, "worlds", "worlds.settingsWorld.settings.difficulty");

        this.clickEntry(player, "worlds.settingsWorld.settings.difficulty");
        this.answer(player, "HARD");
        assertEquals("HARD", this.ess.getWorlds().getEntry("settingsWorld").settings().difficulty().name(),
                "the difficulty typed into the worlds screen did not reach the store: " + this.messages(player));

        this.clickEntry(player, "worlds.settingsWorld.settings.difficulty");
        this.answer(player, "SUPERHARD");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "an unknown difficulty has to tell the admin nothing was changed: " + said);
        assertEquals("HARD", this.ess.getWorlds().getEntry("settingsWorld").settings().difficulty().name(),
                "an unknown difficulty reached the running store");
    }

    @Test
    public void theWorldsScreenRefusesADefaultWorldWithASpace() {
        final PlayerMock player = this.editor("WorldsDefault");
        this.openModuleScreen(player, "worlds", "default-world");

        this.clickEntry(player, "default-world");
        this.answer(player, "two words");

        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a default world with a space has to tell the admin nothing was changed: " + said);
        assertEquals("settingsWorld", this.ess.getWorlds().getDefaultWorldName(),
                "a malformed default world reached the running store");
    }

    @Test
    public void aSwitchThatIsNotTrueOrFalseIsRefusedOnTheTeleportAndBackupScreens() {
        final PlayerMock player = this.editor("SwitchRefusal");
        this.openModuleScreen(player, "teleport", "teleport-safety");

        this.clickEntry(player, "teleport-safety");
        this.answer(player, "maybe");
        final String said = this.messages(player);
        assertTrue(said.contains("Nothing was changed"),
                "a non-boolean teleport switch has to tell the admin nothing was changed: " + said);

        this.openModuleScreen(player, "backup", "backup.always-run");
        this.clickEntry(player, "backup.always-run");
        this.answer(player, "maybe");
        final String backupSaid = this.messages(player);
        assertTrue(backupSaid.contains("Nothing was changed"),
                "a non-boolean backup switch has to tell the admin nothing was changed: " + backupSaid);
        assertFalse(this.ess.getSettings().isAlwaysRunBackup(),
                "a non-boolean answer still switched always-run on");
    }

    @Test
    public void aRefusedWorldsWriteLeavesTheStoreAloneAndSaysNothingWasSaved() throws Exception {
        final PlayerMock player = this.editor("WorldsRefused");
        this.openModuleScreen(player, "worlds", "worlds.settingsWorld.settings.view-distance");
        final File worlds = new File(this.ess.getDataFolder(), "worlds.yml");
        assertTrue(worlds.setWritable(false), "could not make worlds.yml read-only for the refusal case");
        try {
            this.clickEntry(player, "worlds.settingsWorld.settings.view-distance");
            this.answer(player, "14");
            this.server.getScheduler().performTicks(2L);

            final String said = this.messages(player);
            assertTrue(said.contains("Not saved"),
                    "a refused worlds write has to tell the admin nothing was saved: " + said);
            assertEquals(10, this.ess.getWorlds().getEntry("settingsWorld").settings().viewDistance(),
                    "a refused worlds write still changed the running store");
        } finally {
            worlds.setWritable(true);
        }
    }

    @Test
    public void worldsYmlIsAnEditableDocumentUnderItsOwnConfigNode() {
        assertTrue(this.ess.getConfigEditor().knows("worlds.yml"),
                "worlds.yml is not offered by the config editor, so its key screen cannot save");
        assertEquals("essence.config.worlds.yml", this.ess.getConfigEditor().node("worlds.yml"),
                "the worlds document's node is not derived from its reload target");
    }

    @Test
    public void aModuleSwitchedOffStillOffersItsKeyScreenAndEdit() throws Exception {
        final File configFile = new File(this.ess.getDataFolder(), "config.yml");
        final org.bukkit.configuration.file.YamlConfiguration config =
                org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(configFile);
        config.set("modules.teleport.enabled", Boolean.FALSE);
        config.save(configFile);
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(3L);
        assertFalse(this.ess.getModules().isEnabled("teleport"), "the teleport module did not switch off");

        final PlayerMock player = this.editor("TeleportOff");
        this.openModuleScreen(player, "teleport", "teleport-cooldown");
        this.clickEntry(player, "teleport-cooldown");
        this.answer(player, "15");

        assertEquals(15.0D, this.ess.getSettings().getTeleportCooldown(), 0.0001D,
                "a disabled module's key screen did not write its key: " + this.messages(player));
    }

    @Test
    public void aPlayerWithoutTheTprConfigNodeCannotOpenTheRandomTeleportScreen() {
        final PlayerMock plain = this.server.addPlayer("Plain" + ++this.serial);
        final PermissionAttachment attachment = plain.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.config.config.yml", true);
        this.menus.open(plain, MenuHolder.Type.MAIN, 0);
        this.clickEntry(plain, "modules");
        final int index = this.holder(plain).getEntries().indexOf("random-teleport");
        assertTrue(index >= 0, "the modules screen does not list random-teleport");
        if (index >= MenuHolder.PAGE_SIZE) {
            this.menus.open(plain, MenuHolder.Type.MODULES, index / MenuHolder.PAGE_SIZE, null, null,
                    MenuHolder.Type.MAIN);
        }
        this.rightClickEntry(plain, "random-teleport");

        final MenuHolder page = this.holder(plain);
        assertTrue(page.getEntries().contains("random-teleport"),
                "a player without the config node left the modules screen through random-teleport: "
                        + page.getEntries());
        final String said = this.messages(plain);
        assertTrue(said.contains("essence.config.tpr.yml"),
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
        attachment.setPermission("essence.config.tpr.yml", true);
        attachment.setPermission("essence.config.worlds.yml", true);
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
