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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.commands.essence.ResetDataCommand;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence resetdata backups <player>} answers with the backups that belong to that player, newest
 * first, and never with somebody else's.
 *
 * <p>Every confirmed reset writes a file named {@code <uuid>-<epoch-ms>.json} into one folder and nothing in the plugin
 * reads that folder back, so the only way to find a player's backups today is to open the folder and decode the names
 * by hand. A listing that mixed two players' files would hand an operator the wrong record for exactly the question the
 * folder exists to answer, which is why the third file belongs to a second uuid.
 */
public class ResetDataBackupsListTest {

    private static final String BACKUP_FOLDER = "reset-backups";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        clearBackups();
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void settle() {
        TestTeardown.settleAsyncWork(server);
        clearBackups();
    }

    /** The listing names the target's own backups, newest first, and nothing belonging to another uuid. */
    @Test
    public void theListingNamesOnlyTheTargetsBackupsNewestFirst() throws Exception {
        final PlayerMock target = givenPlayer("resetListTarget");
        final PlayerMock stranger = givenPlayer("resetListStranger");
        final File older = backupFile(target, 1000L);
        final File newer = backupFile(target, 2000L);
        final File foreign = backupFile(stranger, 1500L);
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        drainConsole();

        drive(console, "backups", target.getName());
        final String said = drainConsole();

        assertTrue(said.contains(older.getAbsolutePath()) && said.contains(newer.getAbsolutePath()),
            "the console listed no backups for " + target.getName() + ", whose two files are on disk at "
                + older.getAbsolutePath() + " and " + newer.getAbsolutePath() + ". The console read: [" + said + "]");
        assertFalse(said.contains(foreign.getAbsolutePath()),
            "the listing answered " + target.getName() + " with " + stranger.getName() + "'s backup, so an operator "
                + "reading it would plan a restore from another player's record. The console read: [" + said + "]");
        assertTrue(said.indexOf(newer.getAbsolutePath()) < said.indexOf(older.getAbsolutePath()),
            "the listing put the older backup first, so the first line an operator reads is the oldest record in the "
                + "folder. The console read: [" + said + "]");
    }

    /** A player with no backup yet is told so, rather than shown an empty list or an error. */
    @Test
    public void aPlayerWithNoBackupIsToldSo() throws Exception {
        final PlayerMock target = givenPlayer("resetListEmpty");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        drainConsole();

        drive(console, "backups", target.getName());
        final String said = drainConsole();

        assertTrue(said.contains("No reset backup for " + target.getName()),
            "a player with no backup on disk was answered with [" + said + "], which does not say that there is no "
                + "backup to look at: an empty list reads as a listing that failed, and an error sends the operator "
                + "looking for a fault that is not there");
    }

    /**
     * Adds a player and makes Essence know them by name, the way a join does: the command resolves the name it is
     * given through the plugin's own user cache, so a player the plugin has never looked up cannot be the subject of a
     * listing and the case would prove nothing about the reply.
     *
     * @param name the player's name
     * @return the player
     */
    private static PlayerMock givenPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        ess.getUser(player);
        return player;
    }

    /**
     * Runs one invocation of the command the way the dispatcher does, with the sender's own permissions live.
     *
     * @param console the sender
     * @param args the arguments after the label
     */
    private static void drive(final CommandSource console, final String... args) {
        final EssenceTreeNode command = new ResetDataCommand();
        command.setEssence(ess);
        try {
            Essence.TESTING = false;
            command.run(console, "resetdata", args);
        } catch (final Exception refused) {
            throw new IllegalStateException("the command refused " + String.join(" ", args) + ": "
                + refused.getMessage(), refused);
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * Writes one backup file for a player, in the shape the reset writes.
     *
     * @param player the player the backup belongs to
     * @param epochMillis when the reset was confirmed, as the file name records it
     * @return the file
     */
    private static File backupFile(final PlayerMock player, final long epochMillis) throws Exception {
        final File folder = new File(ess.getDataFolder(), BACKUP_FOLDER);
        assertTrue(folder.isDirectory() || folder.mkdirs(),
            "the backup folder " + folder + " could not be created, so nothing below is a backup on disk");
        final UUID id = player.getUniqueId();
        final File file = new File(folder, id + "-" + epochMillis + ".json");
        Files.write(file.toPath(), "{}".getBytes(StandardCharsets.UTF_8));
        assertTrue(file.isFile(), "the backup file " + file + " was not written");
        return file;
    }

    /** Removes the backup folder, files and all, so one case never reads another's fixtures. */
    private static void clearBackups() {
        final File folder = new File(ess.getDataFolder(), BACKUP_FOLDER);
        final File[] children = folder.isDirectory() ? folder.listFiles() : null;
        if (children != null) {
            for (final File child : children) {
                child.delete();
            }
        }
        folder.delete();
    }

    /** Reads everything the console was told since the last read. */
    private String drainConsole() {
        final StringBuilder said = new StringBuilder();
        String next = server.getConsoleSender().nextMessage();
        while (next != null) {
            said.append(org.bukkit.ChatColor.stripColor(next)).append('\n');
            next = server.getConsoleSender().nextMessage();
        }
        return said.toString();
    }
}
