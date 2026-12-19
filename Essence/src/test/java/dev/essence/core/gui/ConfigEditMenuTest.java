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
import dev.essence.core.I18n;
import dev.essence.core.Kit;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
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
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The deciding case for the editor, driven the way an admin drives it: a kit amount, a warp world and a message string
 * are changed through the menus, each is saved, and each is live without a restart.
 *
 * <p>Every value goes through the same path a person's does — the configs page, a file, a key, a prompt, an answer — so
 * a case that passes here cannot pass by writing the file behind the menus' back. A save is proven to write one
 * timestamped backup and to put the file back when the store refuses what was written.</p>
 *
 * <p>One server and one plugin load for the class, as in {@link MenuManagerTest}. {@code Essence.TESTING} is cleared
 * after the load because these gates are real permission checks, and the locale is pinned to English so the message
 * document edits the bundle this class asserts on.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ConfigEditMenuTest {

    /** The slot the list page draws its add-entry button in, as {@code MenuManager.SLOT_ADD_ENTRY} places it. */
    private static final int ADD_ENTRY_SLOT = 52;

    private static final String KIT_ONE_STONE = "kits:\n"
            + "  probe:\n"
            + "    delay: 10\n"
            + "    items:\n"
            + "    - stone 1\n";

    private ServerMock server;
    private Essence ess;
    private MenuManager menus;
    private World worldA;
    private World worldB;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.worldA = this.server.addSimpleWorld("world_a");
        this.worldB = this.server.addSimpleWorld("world_b");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.ess.getI18n().updateLocale("en");
        this.menus = this.ess.getMenus();
        this.stubMetrics();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeTheRunningFiles() throws Exception {
        this.write(new File(this.ess.getDataFolder(), "kits.yml"), KIT_ONE_STONE);
        this.write(this.warpFile(), "world: " + this.worldA.getName() + "\n"
                + "x: 10.5\n"
                + "y: 64.0\n"
                + "z: -30.5\n"
                + "yaw: 0.0\n"
                + "pitch: 0.0\n"
                + "name: probe\n");
        this.ess.getKits().reloadConfig();
        this.ess.getWarps().reloadConfig();
        assertTrue(this.items().contains("stone 1"), "the fixture kit did not load, so no case here edits it");
        assertEquals("world_a", this.ess.getWarps().getWarpWorld("probe"),
                "the fixture warp did not load, so no case here edits it");
    }

    @Test
    public void aKitAmountAWarpWorldAndAMessageStringAreLiveAfterSavingThemInTheMenus() throws Exception {
        final PlayerMock player = this.editor("Decider");

        // Kit amount: kits.yml, its item list, the first entry.
        this.openDocument(player, "kits.yml");
        this.clickEntry(player, "kits.probe.items");
        this.clickSlot(player, 0);
        this.answer(player, "stone 16");
        assertTrue(this.items().contains("stone 16"),
                "the kit still hands out the old amount after the menus saved the new one: " + this.items());

        // Warp world: warps/probe.yml, the world key.
        this.openDocument(player, "warps/probe.yml");
        this.clickEntry(player, "world");
        this.answer(player, this.worldB.getName());
        assertEquals("world_b", this.ess.getWarps().getWarpWorld("probe"),
                "the warp still points at the old world after the menus saved the new one");

        // Message string: the bundle, a key the shipped file already has.
        this.openDocument(player, "messages");
        this.clickEntry(player, "noPerm");
        this.answer(player, "Missing permission: {0}.");
        assertEquals("Missing permission: essence.probe.", I18n.tlLocale(Locale.ENGLISH, "noPerm", "essence.probe"),
                "the bundle still serves the old text after the menus saved the new one");
    }

    @Test
    public void aSaveWritesOneTimestampedBackupOfTheFile() throws Exception {
        final PlayerMock player = this.editor("Backer");
        this.openDocument(player, "kits.yml");
        this.clearBackups();

        this.clickEntry(player, "kits.probe.delay");
        this.answer(player, "20");

        final Set<String> after = this.backupNames();
        assertEquals(1, after.size(), "a save has to leave exactly one timestamped backup: " + after);
        final File backup = new File(this.kitsFile().getParentFile(), after.iterator().next());
        assertTrue(new String(Files.readAllBytes(backup.toPath()), StandardCharsets.UTF_8).contains("delay: 10"),
                "the backup has to hold the file as it was before the save, not the edit");
    }

    @Test
    public void aValueTheReaderCannotUseIsRefusedByItsReasonAndTheFileIsPutBack() throws Exception {
        final PlayerMock player = this.editor("Refused");
        this.openDocument(player, "kits.yml");

        this.clickEntry(player, "kits.probe.delay");
        this.answer(player, "soon");

        final String said = this.messages(player);
        assertTrue(said.contains("a number of seconds"), "the refusal has to be the reader's reason: " + said);
        assertTrue(this.items().contains("stone 1"), "a refused save changed the kit the plugin serves: " + this.items());
        assertTrue(new String(Files.readAllBytes(this.kitsFile().toPath()), StandardCharsets.UTF_8).contains("delay: 10"),
                "a refused save left the refused value in the file, so the next reload would refuse the file itself");
    }

    /**
     * An entry the reader accepts is accepted: a kit's item lines are free text, so a slash, a star, coordinates, a
     * colour code and a colon are all just characters. This is the case the shared {@code SAFE_ENTRY} pattern would
     * have refused, which is why the editor asks the store instead of a regex.
     */
    @Test
    public void aListEntryTheReaderAcceptsIsLiveAfterTheSave() throws Exception {
        final PlayerMock player = this.editor("Added");
        final String entry = "/give * name:&cRed x:10 y:64 z:-30";
        this.openDocument(player, "kits.yml");
        this.openList(player, "kits.probe.items");
        this.clearBackups();

        this.clickSlot(player, ADD_ENTRY_SLOT);
        this.answer(player, entry);

        assertTrue(this.items().contains(entry),
                "the kit the plugin serves does not hand out the entry the page was given: " + this.items());
        assertEquals(2, this.items().size(), "adding one entry changed the list by more than one: " + this.items());
        assertEquals(1, this.backupNames().size(), "one edit is one backup: " + this.backupNames());
    }

    /**
     * The same list, an entry the reader cannot read. {@code 16} is typed as a number and a kit's items have to be
     * lines of text, so the store refuses the draft before the backup and the write: the file is byte for byte what it
     * was and no backup of a file nothing wrote is left behind.
     */
    @Test
    public void aListEntryTheReaderCannotUseIsRefusedAndTheFileIsByteIdentical() throws Exception {
        final PlayerMock player = this.editor("Bad entry");
        final File file = this.kitsFile();
        final byte[] original = Files.readAllBytes(file.toPath());
        this.openDocument(player, "kits.yml");
        this.openList(player, "kits.probe.items");
        this.clearBackups();

        this.clickSlot(player, ADD_ENTRY_SLOT);
        this.answer(player, "16");

        final String said = this.messages(player);
        assertTrue(said.contains("item lines of text"),
                "the refusal has to be the kit reader's own reason: " + said);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()),
                "a refused entry reached kits.yml, so the list was not judged before the write");
        assertTrue(this.backupNames().isEmpty(),
                "a refused entry left a backup of a file nothing wrote: " + this.backupNames());
        assertTrue(this.items().contains("stone 1"), "a refused entry changed the kit being served: " + this.items());
    }

    /** A removal by position is only safe against the list the page was drawn from, so a moved file refuses it. */
    @Test
    public void aRemovalIsRefusedWhenTheFileMovedUnderThePage() throws Exception {
        final PlayerMock player = this.editor("Moved");
        this.openDocument(player, "kits.yml");
        this.openList(player, "kits.probe.items");

        // Somebody else edits the same list while this page is open: the entry at slot zero is no longer the one the
        // operator clicked, so removing it would take out a neighbour that was never on the screen.
        this.write(this.kitsFile(), KIT_ONE_STONE + "    - dirt 1\n");
        this.clickSlot(player, 0, ClickType.RIGHT);

        final String said = this.messages(player);
        assertTrue(said.contains("changed on disk"),
                "a removal against a file that moved has to be refused in words that say why: " + said);
        final MenuHolder page = this.holder(player);
        assertEquals(2, page == null ? -1 : page.getEntries().size(),
                "the list was not drawn again from the file, so the operator is still looking at a list that is gone");
        assertTrue(page.getEntries().contains("dirt 1"),
                "the redraw does not show the entry the file gained: " + page.getEntries());
    }

    /**
     * The removal guard belongs to every write, not only to a removal: the draft holds the whole file as it was when
     * the page opened, so a scalar edit saved after somebody else wrote that file puts the stale tree back on disk
     * and the other operator's change is gone with nothing said.
     */
    @Test
    public void aScalarEditIsRefusedWhenTheFileMovedUnderThePage() throws Exception {
        final PlayerMock player = this.editor("Movedscalar");
        this.openDocument(player, "kits.yml");
        this.clearBackups();

        this.write(this.kitsFile(), KIT_ONE_STONE + "    - dirt 1\n");
        this.clickEntry(player, "kits.probe.delay");
        this.answer(player, "20");

        final String onDisk = this.text(this.kitsFile());
        assertTrue(onDisk.contains("dirt 1"),
                "the save wrote the stale draft over the file and took somebody else's entry with it: " + onDisk);
        assertTrue(this.messages(player).contains("changed on disk"),
                "the editor was not told the file had moved: " + this.messages(player));
    }

    /** The same entry twice is a duplicate, and says which entry it matched. */
    @Test
    public void aDuplicateEntryIsRefusedAndNotAddedTwice() throws Exception {
        final PlayerMock player = this.editor("Twice");
        this.openDocument(player, "kits.yml");
        this.openList(player, "kits.probe.items");

        this.clickSlot(player, ADD_ENTRY_SLOT);
        this.answer(player, "stone 1");

        final String said = this.messages(player);
        assertTrue(said.contains("stone 1"), "the refusal has to name the entry it matched: " + said);
        assertEquals(1, this.items().size(), "the duplicate reached the kit: " + this.items());
    }

    /** A removal that is safe writes one backup and the store serves the shorter list with no restart. */
    @Test
    public void aRemovedEntryIsGoneFromTheStoreAfterTheSave() throws Exception {
        final PlayerMock player = this.editor("Removed");
        this.openDocument(player, "kits.yml");
        this.openList(player, "kits.probe.items");
        this.clearBackups();

        this.clickSlot(player, 0, ClickType.RIGHT);
        // The reload swaps a tick after the write, so the store is read once that has run.
        this.server.getScheduler().performTicks(3L);

        assertTrue(this.items().isEmpty(), "the kit still hands out the removed entry: " + this.items());
        assertEquals(1, this.backupNames().size(), "one removal is one backup: " + this.backupNames());
    }

    /**
     * The one file whose store judges a draft: config.yml. What is asserted is that a value the store cannot read never
     * reaches the disk at all — no restore, no backup of a file nothing wrote — because {@code Settings.problemsIn} ran
     * before the backup and the write. The kits above keep the older order for now, which is why their refusal is
     * proven by the file being put back.
     */
    @Test
    public void aConfigValueTheStoreRefusesIsNeverWritten() throws Exception {
        final PlayerMock player = this.editor("Checked");
        final File file = this.configFile();
        final byte[] original = Files.readAllBytes(file.toPath());
        this.clearBackups(file);

        this.openDocument(player, "config.yml");
        this.clickEntry(player, "minimum-pay-amount");
        this.answer(player, "soon");

        final String said = this.messages(player);
        assertTrue(said.contains("minimum-pay-amount") && said.contains("a number"),
                "the refusal has to be the store's own reason: " + said);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()),
                "a refused value reached config.yml, so the check did not run before the write");
        assertTrue(this.backupsOf(file).isEmpty(),
                "a refused value left a backup of a file nothing wrote: " + this.backupsOf(file));
    }

    @Test
    public void aSettingChangedInConfigYmlIsLiveAfterTheSave() throws Exception {
        final PlayerMock player = this.editor("Settings");
        final boolean before = this.ess.getSettings().isTeleportSafetyEnabled();

        this.openDocument(player, "config.yml");
        this.clickEntry(player, "teleport-safety");
        this.answer(player, String.valueOf(!before));

        assertEquals(!before, this.ess.getSettings().isTeleportSafetyEnabled(),
                "the plugin still serves the old teleport-safety after the menus saved the new one");
        assertTrue(this.text(this.configFile()).contains("teleport-safety: " + !before),
                "config.yml does not hold the value that was saved: " + this.text(this.configFile()));
    }

    @Test
    public void withoutTheFilesNodeTheKeysPageDoesNotOpen() throws Exception {
        final PlayerMock player = this.server.addPlayer("NoEdit");
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.reload", true);

        this.menus.open(player, MenuHolder.Type.CONFIG_FILES, 0);
        final MenuHolder files = this.holder(player);
        this.menus.handleClick(player, files, files.getEntries().indexOf("kits.yml"), ClickType.LEFT);

        final MenuHolder page = this.holder(player);
        assertEquals(MenuHolder.Type.CONFIG_FILES, page.getType(),
                "a player without essence.config.kits.yml was shown the keys of kits.yml");
        assertTrue(this.messages(player).contains("permission"), "the refusal should name the permission");
    }

    private void openDocument(final PlayerMock player, final String documentId) {
        this.menus.open(player, MenuHolder.Type.CONFIG_FILES, 0);
        final MenuHolder files = this.holder(player);
        assertNotNull(files, "the files page did not open");
        final int slot = files.getEntries().indexOf(documentId);
        assertTrue(slot >= 0, "the files page does not offer " + documentId + ": " + files.getEntries());
        this.menus.handleClick(player, files, slot, ClickType.LEFT);
        final MenuHolder keys = this.holder(player);
        assertNotNull(keys, "the keys page did not open for " + documentId);
        assertEquals(MenuHolder.Type.CONFIG_KEYS, keys.getType(),
                "the keys page did not open for " + documentId + ": " + this.messages(player));
        assertEquals(documentId, keys.getTarget(), "the keys page was drawn for another file");
    }

    /** Clicks one entry, turning its page first when the entry is not on the page the menu is showing. */
    private void clickEntry(final PlayerMock player, final String entry) {
        final MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        final int page = index / MenuHolder.PAGE_SIZE;
        if (page != holder.getPage()) {
            this.menus.open(player, holder.getType(), page, holder.getTarget(), holder.getCategory(), holder.getParent());
        }
        this.menus.handleClick(player, this.holder(player), index % MenuHolder.PAGE_SIZE, ClickType.LEFT);
    }

    private void clickSlot(final PlayerMock player, final int slot) {
        this.menus.handleClick(player, this.holder(player), slot, ClickType.LEFT);
    }

    private void clickSlot(final PlayerMock player, final int slot, final ClickType click) {
        this.menus.handleClick(player, this.holder(player), slot, click);
    }

    /** Opens one list of the document already open, which is the page add, edit and remove are driven from. */
    private void openList(final PlayerMock player, final String path) {
        final MenuHolder keys = this.holder(player);
        final int index = keys.getEntries().indexOf(path);
        assertTrue(index >= 0, "the keys page does not offer the list " + path + ": " + keys.getEntries());
        this.menus.handleClick(player, keys, index % MenuHolder.PAGE_SIZE, ClickType.LEFT);
        final MenuHolder list = this.holder(player);
        assertEquals(MenuHolder.Type.CONFIG_LIST, list == null ? null : list.getType(),
                "the list page did not open for " + path + ": " + this.messages(player));
    }

    /** Answers the prompt the last click opened, runs the save and the swap tick, and returns what the player was told. */
    private void answer(final PlayerMock player, final String text) {
        assertTrue(this.menus.handleChat(player, text), "the click did not leave a prompt to answer");
        this.server.getScheduler().performTicks(3L);
    }

    private PlayerMock editor(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        final PermissionAttachment attachment = player.addAttachment(this.ess);
        attachment.setPermission("essence.essence", true);
        attachment.setPermission("essence.gui.use", true);
        attachment.setPermission("essence.reload", true);
        attachment.setPermission("essence.config.kits.yml", true);
        attachment.setPermission("essence.config.warps", true);
        attachment.setPermission("essence.config.messages", true);
        attachment.setPermission("essence.config.config.yml", true);
        return player;
    }

    private MenuHolder holder(final PlayerMock player) {
        final Inventory top = player.getOpenInventory() == null ? null : player.getOpenInventory().getTopInventory();
        return top != null && top.getHolder() instanceof MenuHolder ? (MenuHolder) top.getHolder() : null;
    }

    private File kitsFile() {
        return new File(this.ess.getDataFolder(), "kits.yml");
    }

    private File warpFile() {
        final File folder = new File(this.ess.getDataFolder(), "warps");
        //noinspection ResultOfMethodCallIgnored
        folder.mkdirs();
        return new File(folder, "probe.yml");
    }

    private List<String> items() throws Exception {
        return new Kit("probe", this.ess).getItems();
    }

    private void write(final File file, final String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    /** Removes the backups the earlier cases in this class left: one save is one backup, counted from none. */
    private void clearBackups() {
        this.clearBackups(this.kitsFile());
    }

    private void clearBackups(final File file) {
        for (final String name : this.backupsOf(file)) {
            //noinspection ResultOfMethodCallIgnored
            new File(file.getParentFile(), name).delete();
        }
    }

    /** The backups beside kits.yml, by name: the cases in this class share one data folder. */
    private Set<String> backupNames() {
        return this.backupsOf(this.kitsFile());
    }

    private Set<String> backupsOf(final File file) {
        final Set<String> names = new TreeSet<>();
        final File[] backups = file.getParentFile()
                .listFiles((dir, name) -> name.startsWith(file.getName() + ".") && name.endsWith(".bak"));
        if (backups != null) {
            for (final File backup : backups) {
                names.add(backup.getName());
            }
        }
        return names;
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private String text(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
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
}
