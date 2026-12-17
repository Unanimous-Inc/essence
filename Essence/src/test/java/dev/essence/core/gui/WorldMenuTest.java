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

import dev.essence.api.v2.services.WorldSpawn;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.Worlds;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.worlds.ViewDistanceWorld;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the world screens: the list, the per-world page, and the create and delete flows.
 *
 * <p>Two things are the point of these cases and both are asserted rather than assumed. A setting click is the
 * {@code /world settings} line it stands for, so the value written and the refusal for a value the store will not
 * take are the command's, never a second implementation of them. And every screen is gated on the node of the
 * command that would run it, compared here against the message the real command produces for the same player -
 * a screen that refuses with its own wording is the defect class G1 fixed for homes.</p>
 *
 * <p>The world is a {@link ViewDistanceWorld} because mockbukkit 4.76.1 aborts on {@code getViewDistance}, an abort
 * being a SKIPPED case in a green build. The server answers {@code getWorldContainer} with a real folder for the
 * same reason: create and delete resolve a world's folder through it.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldMenuTest {

    private static final String WORLD = "menuWorld";
    private static final String OTHER_WORLD = "farWorld";
    private static final List<String> SETTINGS_IDS = Arrays.asList(
            "difficulty", "pvp", "view-distance", "keep-spawn-loaded", "spawn", "gamemode", "gamemode-enforce");

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private ViewDistanceWorld world;
    private ViewDistanceWorld otherWorld;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock(new WorldFolderServer());
        this.world = new ViewDistanceWorld(WORLD);
        this.otherWorld = new ViewDistanceWorld(OTHER_WORLD);
        this.server.addWorld(this.world);
        this.server.addWorld(this.otherWorld);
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

    @Test
    public void theMainMenuOffersTheWorldsEntryOnlyWithTheWorldNode() {
        final PlayerMock player = this.player("Worldless");
        this.menus.openMain(player);
        assertFalse(this.holder(player).getEntries().contains("worlds"),
                "the worlds entry waits for essence.world");

        player.addAttachment(this.ess, "essence.world", true);
        this.menus.openMain(player);
        assertTrue(this.holder(player).getEntries().contains("worlds"),
                "the worlds entry appears once the command's node is held");
    }

    @Test
    public void theWorldsScreenListsEveryLoadedWorld() {
        final PlayerMock player = this.worldPlayer("Worlds");

        this.menus.openMain(player);
        final MenuHolder main = this.holder(player);
        this.menus.handleClick(player, main, main.getEntries().indexOf("worlds"), ClickType.LEFT);

        final MenuHolder worlds = this.holder(player);
        assertEquals(MenuHolder.Type.WORLDS, worlds.getType());
        assertTrue(worlds.getEntries().contains(WORLD), "the worlds screen lists the world the server loaded");
        assertTrue(worlds.getEntries().contains(OTHER_WORLD), "and every other loaded world");
        assertTrue(player.getOpenInventory().getTitle().contains("Worlds"), "the title names the screen");
    }

    @Test
    public void aPlayerWithoutTheSettingsNodeCannotOpenAWorldPage() {
        final PlayerMock player = this.worldPlayer("NoSettings");
        this.server.dispatchCommand(player, "world settings " + WORLD);
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/world settings refuses the player who lacks essence.world.settings");

        this.menus.open(player, MenuHolder.Type.WORLDS, 0);
        final MenuHolder worlds = this.holder(player);
        this.menus.handleClick(player, worlds, worlds.getEntries().indexOf(WORLD), ClickType.LEFT);

        assertEquals(commandSays, this.drain(player), "the screen refuses with the command's own noPerm line");
        assertEquals(MenuHolder.Type.WORLDS, this.holder(player).getType(), "a refused click leaves the list open");
    }

    @Test
    public void aPlayerWithTheSubCommandNodeButNotTheWorldNodeIsRefusedAtTheListEntry() {
        final PlayerMock player = this.player("NoWorld");
        player.addAttachment(this.ess, "essence.world.settings", true);
        player.addAttachment(this.ess, "essence.world.delete", true);

        this.server.dispatchCommand(player, "world settings " + WORLD);
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/world refuses the player who lacks essence.world");

        this.menus.open(player, MenuHolder.Type.WORLDS, 0);

        assertEquals(commandSays, this.drain(player),
                "the list refuses with the line /world sends for the node that is missing");
        assertFalse(this.isMenuOpen(player), "a refused list opens nothing");

        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);

        assertEquals(commandSays, this.drain(player), "and so does the page behind it");
        assertFalse(this.isMenuOpen(player), "a refused page opens nothing");
    }

    @Test
    public void theWorldPageOffersTheSettingsTheCommandWrites() {
        final PlayerMock player = this.worldPlayer("Settings");
        player.addAttachment(this.ess, "essence.world.settings", true);

        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);

        final MenuHolder page = this.holder(player);
        assertEquals(MenuHolder.Type.WORLD_DETAIL, page.getType());
        assertEquals(WORLD, page.getTarget(), "the page is about the world it was opened for");
        assertEquals(SETTINGS_IDS, page.getEntries(), "the page is the settings /world settings takes, and no delete");
    }

    @Test
    public void theWorldPageHidesDeleteFromAPlayerWithoutIt() {
        final PlayerMock player = this.worldPlayer("SettingsOnly");
        player.addAttachment(this.ess, "essence.world.settings", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        assertFalse(this.holder(player).getEntries().contains("delete"), "no delete without essence.world.delete");

        player.addAttachment(this.ess, "essence.world.delete", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        assertTrue(this.holder(player).getEntries().contains("delete"), "delete appears with essence.world.delete");
    }

    @Test
    public void aStaleSettingClickRefusesWithTheCommandLine() {
        final PlayerMock player = this.worldPlayer("StaleSettings");
        final PermissionAttachment settings = player.addAttachment(this.ess, "essence.world.settings", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        final MenuHolder page = this.holder(player);
        final int slot = page.getEntries().indexOf("difficulty");

        // The page was built while the node was held, so the click reaches its own guard.
        settings.remove();
        this.server.dispatchCommand(player, "world settings " + WORLD + " difficulty");
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/world settings refuses once the node is gone");
        final Object before = this.world.getDifficulty();

        this.menus.handleClick(player, page, slot, ClickType.LEFT);

        assertEquals(commandSays, this.drain(player), "the click answers with the command's own noPerm line");
        assertEquals(before, this.world.getDifficulty(), "the refused click changed nothing");
    }

    @Test
    public void aDifficultyClickWritesThroughTheWorldCommand() {
        final PlayerMock player = this.worldPlayer("Difficulty");
        player.addAttachment(this.ess, "essence.world.settings", true);
        this.world.setDifficulty(org.bukkit.Difficulty.NORMAL);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        final MenuHolder page = this.holder(player);

        this.menus.handleClick(player, page, page.getEntries().indexOf("difficulty"), ClickType.LEFT);

        assertEquals(org.bukkit.Difficulty.HARD, this.world.getDifficulty(),
                "a left click cycled the world's difficulty through /world settings");
        assertEquals(org.bukkit.Difficulty.HARD, this.ess.getWorlds().getEntry(WORLD).settings().difficulty(),
                "the store recorded what the click wrote");
        assertEquals(MenuHolder.Type.WORLD_DETAIL, this.holder(player).getType(), "the page is shown again");
    }

    @Test
    public void aRightClickStopsManagingASetting() {
        final PlayerMock player = this.worldPlayer("Unmanage");
        player.addAttachment(this.ess, "essence.world.settings", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);

        this.menus.handleClick(player, this.holder(player), this.holder(player).getEntries().indexOf("pvp"),
                ClickType.RIGHT);

        assertNull(this.ess.getWorlds().getEntry(WORLD).settings().pvp(),
                "a right click wrote UNCHANGED, so the world keeps the pvp its operator set");
    }

    @Test
    public void theSpawnSettingTakesWhereTheViewerStands() {
        final PlayerMock player = this.worldPlayer("Spawner");
        player.addAttachment(this.ess, "essence.world.settings", true);
        player.teleport(new Location(this.world, 4.5, 70, 4.5));
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);

        this.menus.handleClick(player, this.holder(player), this.holder(player).getEntries().indexOf("spawn"),
                ClickType.LEFT);

        // The file keeps the exact point; mockbukkit's World#setSpawnLocation rounds the live one to a block, so
        // the world is asked only whether it moved to the block the viewer stood in.
        final WorldSpawn recorded = this.ess.getWorlds().getEntry(WORLD).settings().spawn();
        assertNotNull(recorded, "the spawn setting recorded the viewer's own position");
        assertEquals(4.5, recorded.x(), 0.001, "the spawn setting took the viewer's x");
        assertEquals(4.5, recorded.z(), 0.001, "the spawn setting took the viewer's z");
        assertEquals(4, this.world.getSpawnLocation().getBlockX(), "the live world moved to that block");
    }

    @Test
    public void theSpawnSettingRefusesWhenTheViewerIsElsewhere() {
        final PlayerMock player = this.worldPlayer("Elsewhere");
        player.addAttachment(this.ess, "essence.world.settings", true);
        player.teleport(new Location(this.otherWorld, 1, 70, 1));
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        final MenuHolder page = this.holder(player);

        this.server.dispatchCommand(player, "world settings " + WORLD + " spawn");
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/world settings refuses a spawn set from another world");

        this.menus.handleClick(player, page, page.getEntries().indexOf("spawn"), ClickType.LEFT);

        assertEquals(commandSays, this.drain(player), "the click shows the command's own refusal");
    }

    @Test
    public void theEnforceSwitchTurnsEnforcementOnAndOff() {
        final PlayerMock player = this.worldPlayer("Enforcer");
        player.addAttachment(this.ess, "essence.world.settings", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);

        this.menus.handleClick(player, this.holder(player),
                this.holder(player).getEntries().indexOf("gamemode-enforce"), ClickType.LEFT);

        assertTrue(this.ess.getWorlds().getEntry(WORLD).settings().gamemodeEnforced(),
                "the switch turned enforcement on");
        assertEquals(GameMode.SURVIVAL, this.ess.getWorlds().getEntry(WORLD).settings().gamemode(),
                "the mode it enforces is the one offered when the file records none");

        this.menus.handleClick(player, this.holder(player),
                this.holder(player).getEntries().indexOf("gamemode-enforce"), ClickType.LEFT);

        assertFalse(this.ess.getWorlds().getEntry(WORLD).settings().gamemodeEnforced(),
                "a second click stopped enforcing it");
    }

    @Test
    public void theCreateButtonNeedsTheCreateNode() {
        final PlayerMock player = this.player("NoCreate");
        player.addAttachment(this.ess, "essence.world", true);
        this.menus.open(player, MenuHolder.Type.WORLDS, 0);

        assertFalse(this.menus.handleChat(player, "ghostWorld"),
                "a player who may not create worlds has no prompt waiting for a name");
    }

    @Test
    public void aStaleCreateClickRefusesWithTheCommandLine() {
        final PlayerMock player = this.worldPlayer("StaleCreate");
        final PermissionAttachment create = player.addAttachment(this.ess, "essence.world.create", true);
        this.menus.open(player, MenuHolder.Type.WORLDS, 0);
        final MenuHolder list = this.holder(player);

        create.remove();
        this.server.dispatchCommand(player, "world create ghostWorld NORMAL");
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/world create refuses once the node is gone");

        this.menus.handleClick(player, list, MenuHolder.SLOT_ACTION, ClickType.LEFT);

        assertEquals(commandSays, this.drain(player), "the button answers with the command's own noPerm line");
        assertFalse(this.menus.handleChat(player, "ghostWorld"), "and opens no prompt to type a name into");
    }

    @Test
    public void creatingTakesTheTypedNameAndTheCommandDefaults() {
        final PlayerMock player = this.worldPlayer("Creator");
        player.addAttachment(this.ess, "essence.world.create", true);
        this.menus.open(player, MenuHolder.Type.WORLDS, 0);

        this.menus.handleClick(player, this.holder(player), MenuHolder.SLOT_ACTION, ClickType.LEFT);
        assertTrue(this.menus.hasPendingSignInput(player) || this.menus.handleChat(player, "newworld"),
                "the create button asks for a name");

        this.menus.runWorldCreate(player, "newworld");

        assertNotNull(this.server.getWorld("newworld"), "the name was handed to /world create");
        assertEquals(World.Environment.NORMAL, this.ess.getWorlds().getEntry("newworld").type(),
                "the defaults the command takes are what the screen asked for");
    }

    @Test
    public void aStaleDeleteClickOpensNoConfirmation() {
        final PlayerMock player = this.worldPlayer("StaleDelete");
        player.addAttachment(this.ess, "essence.world.settings", true);
        final PermissionAttachment delete = player.addAttachment(this.ess, "essence.world.delete", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        final MenuHolder page = this.holder(player);
        final int slot = page.getEntries().indexOf("delete");
        assertTrue(slot >= 0, "a player who may delete is offered it");

        delete.remove();
        this.server.dispatchCommand(player, "world delete " + WORLD);
        final List<String> commandSays = this.drain(player);

        this.menus.handleClick(player, page, slot, ClickType.LEFT);

        assertEquals(commandSays, this.drain(player), "the delete refuses with /world delete's own line");
        assertFalse(this.menus.handleChat(player, WORLD), "and never opens the typed confirmation");
    }

    @Test
    public void deletingAsksForTheWorldNameTypedBack() {
        final PlayerMock player = this.worldPlayer("Deleter");
        player.addAttachment(this.ess, "essence.world.settings", true);
        player.addAttachment(this.ess, "essence.world.delete", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        final MenuHolder page = this.holder(player);

        this.menus.handleClick(player, page, page.getEntries().indexOf("delete"), ClickType.LEFT);
        assertTrue(this.menus.hasPendingSignInput(player) || this.menus.handleChat(player, "notTheName"),
                "the delete asks for the world's name before it runs");

        this.menus.runWorldDelete(player, WORLD, "notTheName");

        final String refusal = this.drain(player).toString();
        assertTrue(refusal.contains(WORLD), "the mismatch names the world it wanted: " + refusal);
        assertNotNull(this.server.getWorld(WORLD), "a mistyped confirmation deleted nothing");
    }

    @Test
    public void aConfirmedDeleteRunsTheWorldDeleteCommand() {
        final PlayerMock player = this.worldPlayer("Confirmer");
        player.addAttachment(this.ess, "essence.world.settings", true);
        player.addAttachment(this.ess, "essence.world.delete", true);
        // A name with no folder and no loaded world, so the command refuses before it resolves one: mockbukkit
        // leaves World#getWorldFolder unimplemented, and an abort would report this case as SKIPPED.
        final String ghost = "ghostWorld";

        this.server.dispatchCommand(player, "world delete " + ghost);
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/world delete refuses a world that has no folder");

        this.menus.runWorldDelete(player, ghost, ghost);

        assertEquals(commandSays, this.drain(player),
                "the typed confirmation ran /world delete, which refused in the command's own words");
        assertNull(this.server.getWorld(ghost), "the refused delete created nothing");
    }

    @Test
    public void theWorldsFileIsTheOneTheCommandWrites() {
        final PlayerMock player = this.worldPlayer("Writer");
        player.addAttachment(this.ess, "essence.world.settings", true);
        this.menus.open(player, MenuHolder.Type.WORLD_DETAIL, 0, WORLD, null, MenuHolder.Type.WORLDS);
        final MenuHolder page = this.holder(player);
        final boolean heldNow = this.world.getKeepSpawnInMemory();

        this.menus.handleClick(player, page, page.getEntries().indexOf("keep-spawn-loaded"), ClickType.LEFT);
        assertNotNull(this.ess.getWorlds().getEntry(WORLD).keepSpawnLoadedSetting(),
                "the click recorded the setting through the store");
        assertEquals(!heldNow, this.ess.getWorlds().getEntry(WORLD).keepSpawnLoadedSetting().booleanValue(),
                "a click switches the setting, so the file holds the opposite of what the world had");

        final File file = new File(this.ess.getDataFolder(), Worlds.FILE_NAME);
        assertTrue(file.isFile(), "the store wrote worlds.yml");
    }

    /** Reads everything a player was sent since the last drain, in order. */
    private List<String> drain(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
    }

    /**
     * MockBukkit leaves a view behind after a close, and hands out a fresh view on every call, so the top inventory
     * is read once: asking twice can answer a live one and then a null.
     */
    private boolean isMenuOpen(final PlayerMock player) {
        final org.bukkit.inventory.InventoryView view = player.getOpenInventory();
        if (view == null) {
            return false;
        }
        final org.bukkit.inventory.Inventory top = view.getTopInventory();
        return top != null && top.getHolder() instanceof MenuHolder;
    }

    private MenuHolder holder(final PlayerMock player) {
        final org.bukkit.inventory.InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final org.bukkit.inventory.Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private PlayerMock player(final String name) {
        this.serial++;
        return this.server.addPlayer(name + this.serial);
    }

    /**
     * A player who may run {@code /world} itself, which every sub-command sits behind: without the base node the
     * dispatch is refused before the sub-command's own node is ever asked for.
     */
    private PlayerMock worldPlayer(final String name) {
        final PlayerMock player = this.player(name);
        player.addAttachment(this.ess, "essence.world", true);
        return player;
    }

    /** mockbukkit leaves {@code Server#getWorldContainer} unimplemented, and create and delete resolve folders there. */
    private static final class WorldFolderServer extends ServerMock {

        private final File container;

        WorldFolderServer() {
            File folder;
            try {
                folder = Files.createTempDirectory("essence-world-menu").toFile();
            } catch (final IOException failed) {
                folder = new File(System.getProperty("java.io.tmpdir"), "essence-world-menu");
                folder.mkdirs();
            }
            this.container = folder;
        }

        @Override
        public File getWorldContainer() {
            return this.container;
        }
    }
}
