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
import dev.essence.core.ISettings;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.edit.ConfigDocument;
import dev.essence.core.config.edit.ConfigEditor;
import dev.essence.core.CommandSource;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins scalar editing end to end, in the order the save runs: a value the store judges first, a backup, the write, and
 * a reload through the same service every other reload uses.
 *
 * <p>The loud case is the first one: after a save the plugin <em>serves</em> the new value with no restart, the file
 * holds it, and a timestamped copy of the file as it was sits beside it. The second case is the one that matters most
 * in the other direction: a value the store would refuse leaves the file byte for byte as it was, with no backup
 * written, because the check runs before anything touches the disk. Neither is asserted from the screen's own state -
 * both read the store and the file.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ConfigEditLiveTest {

    private static final String FILE = "config.yml";
    private static final String NODE = "essence.config.config.yml";
    private static final String KEY = "teleport-safety";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("editWorld");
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
    public void aChangedScalarIsLiveAfterTheSaveWithNoRestart() {
        final PlayerMock player = this.player("Editor");
        player.addAttachment(this.ess, NODE, true);
        final ISettings settings = this.ess.getSettings();
        final boolean before = settings.isTeleportSafetyEnabled();
        final String wanted = before ? "false" : "true";
        final File file = new File(this.ess.getDataFolder(), FILE);
        final byte[] original = this.bytes(file);

        this.menus.open(player, MenuHolder.Type.CONFIG_FILES, 0);
        final MenuHolder files = this.holder(player);
        this.menus.handleClick(player, files, files.getEntries().indexOf(FILE), ClickType.LEFT);
        final MenuHolder keys = this.pageHolding(player, MenuHolder.Type.CONFIG_KEYS, FILE, KEY);
        assertEquals(MenuHolder.Type.CONFIG_KEYS, keys.getType(), "the file's keys are the editor's page");

        this.menus.handleClick(player, keys, keys.getEntries().indexOf(KEY), ClickType.LEFT);
        assertTrue(this.menus.handleChat(player, wanted), "the value is typed into the prompt the page opened");
        this.server.getScheduler().performTicks(8L);

        assertEquals(!before, settings.isTeleportSafetyEnabled(),
                "the plugin serves the new value with no restart");
        assertTrue(this.text(file).contains(KEY + ": " + wanted), "and the file holds it: " + this.text(file));
        final File backup = this.backupOf(file);
        assertNotNull(backup, "a backup of the file as it was sits beside it");
        assertArrayEquals(original, this.bytes(backup), "and holds exactly what the file held before the save");

        this.write(file, new String(original, StandardCharsets.UTF_8));
        this.ess.getConfigReload().reload(java.util.Collections.singletonList(FILE), results -> { });
        this.server.getScheduler().performTicks(3L);
        backup.delete();
    }

    @Test
    public void anInvalidValueLeavesTheFileByteIdentical() {
        final ConfigEditor editor = this.ess.getConfigEditor();
        final File file = new File(this.ess.getDataFolder(), FILE);
        final byte[] before = this.bytes(file);
        final int backupsBefore = this.backupsOf(file).size();

        final ConfigDocument document;
        try {
            document = editor.open(FILE);
        } catch (final Exception unreadable) {
            throw new AssertionError("the fixture's config.yml opens as a draft", unreadable);
        }
        // A pattern DecimalFormat will not accept: the store's own rule, rejected before the file is touched.
        document.setValue("currency-format", "(((");

        final List<ConfigProblem> refused = document.save(this.ess.getConfigReload(),
                new CommandSource(this.ess, this.server.getConsoleSender()), this.ess.getConfigReload().ids());

        assertFalse(refused.isEmpty(), "the store refused the value");
        assertTrue(refused.get(0).describe().contains("decimal pattern"),
                "with its own reason: " + refused.get(0).describe());
        assertArrayEquals(before, this.bytes(file), "the file is byte for byte what it was");
        assertEquals(backupsBefore, this.backupsOf(file).size(), "and no backup was written for a value that never landed");
    }

    @Test
    public void aFileWhoseRulesCannotBeCheckedIsNotWritten() {
        final ConfigEditor editor = this.ess.getConfigEditor();
        final File file = new File(this.ess.getDataFolder(), "messages.properties");
        final byte[] before = this.bytes(file);

        final ConfigDocument document;
        try {
            document = editor.open("messages");
        } catch (final Exception unreadable) {
            throw new AssertionError("the fixture's messages.properties opens as a draft", unreadable);
        }
        final String path = document.paths().get(0);
        document.setValue(path, "changed by a test");

        final List<ConfigProblem> refused = document.save(this.ess.getConfigReload(),
                new CommandSource(this.ess, this.server.getConsoleSender()), this.ess.getConfigReload().ids());

        assertFalse(refused.isEmpty(), "a file with no tree to check is not written unchecked");
        assertTrue(refused.get(0).describe().contains("cannot check this file"),
                "and says so: " + refused.get(0).describe());
        assertArrayEquals(before, this.bytes(file), "the file is byte for byte what it was");
    }

    @Test
    public void editingIsGatedOnTheFilesOwnNode() {
        final PlayerMock viewer = this.player("Unprivileged");
        this.menus.open(viewer, MenuHolder.Type.CONFIG_FILES, 0);
        final MenuHolder files = this.holder(viewer);

        this.menus.handleClick(viewer, files, files.getEntries().indexOf(FILE), ClickType.LEFT);

        final String said = this.drain(viewer).toString();
        assertTrue(said.contains(NODE), "the refusal names the file's own node: " + said);
        assertEquals(MenuHolder.Type.CONFIG_FILES, this.holder(viewer).getType(), "and no draft is opened");
    }

    /** Opens the page of a document that holds this path, so a long file is read where the path is drawn. */
    private MenuHolder pageHolding(final PlayerMock player, final MenuHolder.Type type, final String target,
                                   final String entry) {
        this.menus.open(player, type, 0, target, null, MenuHolder.Type.CONFIG_FILES);
        final int index = this.holder(player).getEntries().indexOf(entry);
        assertTrue(index >= 0, "expected " + entry + " among the entries of " + target);
        if (index >= MenuHolder.PAGE_SIZE) {
            this.menus.open(player, type, index / MenuHolder.PAGE_SIZE, target, null, MenuHolder.Type.CONFIG_FILES);
        }
        return this.holder(player);
    }

    /** The newest backup of one file, or null when none was made. */
    private File backupOf(final File file) {
        final List<File> backups = this.backupsOf(file);
        return backups.isEmpty() ? null : backups.get(backups.size() - 1);
    }

    private List<File> backupsOf(final File file) {
        final File[] siblings = file.getParentFile().listFiles();
        final List<File> backups = new ArrayList<>();
        if (siblings == null) {
            return backups;
        }
        final List<String> names = new ArrayList<>();
        for (final File sibling : siblings) {
            if (sibling.getName().startsWith(file.getName() + ".") && sibling.getName().endsWith(".bak")) {
                names.add(sibling.getName());
            }
        }
        java.util.Collections.sort(names);
        for (final String name : names) {
            backups.add(new File(file.getParentFile(), name));
        }
        return backups;
    }

    private byte[] bytes(final File file) {
        try {
            return Files.readAllBytes(file.toPath());
        } catch (final IOException unreadable) {
            throw new AssertionError("could not read " + file.getName(), unreadable);
        }
    }

    private String text(final File file) {
        return new String(this.bytes(file), StandardCharsets.UTF_8);
    }

    private void write(final File file, final String text) {
        try {
            Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException failed) {
            throw new AssertionError("could not write " + file.getName(), failed);
        }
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

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private PlayerMock player(final String name) {
        this.serial++;
        return this.server.addPlayer(name + this.serial);
    }
}
