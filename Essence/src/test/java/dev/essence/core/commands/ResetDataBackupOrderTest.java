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
import dev.essence.core.User;
import dev.essence.core.commands.essence.ResetDataCommand;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a confirmed reset clears nothing until its backup is on disk, and that a second reset while that backup is
 * being written is refused rather than queued.
 *
 * <p>{@code ResetDataCommand#erase} has to copy one player's data to disk before it deletes a single record, and two
 * backups writing into the same folder beside a clear racing the other's write is a corrupt pair. The two cases drive
 * the real sequence to its last answer: one asks for a second reset immediately afterwards, the other blocks the
 * backup folder so the write cannot land and reads the runs back off the stores.
 */
public class ResetDataBackupOrderTest {

    private static final String BACKUP_FOLDER = "reset-backups";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("resetOrderWorld");
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetFolder() {
        clearBackups();
    }

    @AfterEach
    public void settle() {
        settleErase();
        clearBackups();
    }

    /**
     * Removes whatever an earlier case left at the backup path, file or folder alike: one case writes a real backup
     * there and the next blocks the same path with a file, so a cleanup that only handles the file leaves the second
     * case failing on the first one's leftovers.
     */
    private static void clearBackups() {
        final File folder = new File(ess.getDataFolder(), BACKUP_FOLDER);
        if (!folder.exists()) {
            return;
        }
        final File[] children = folder.isDirectory() ? folder.listFiles() : null;
        if (children != null) {
            for (final File child : children) {
                if (!child.delete() && child.exists()) {
                    throw new IllegalStateException("the previous case left " + child + " in place");
                }
            }
        }
        if (!folder.delete() && folder.exists()) {
            throw new IllegalStateException("the previous case left " + folder + " in place");
        }
    }

    /** A second reset for the same target, straight after the last answer, is refused. */
    @Test
    public void aSecondResetWhileTheBackupIsBeingWrittenIsRefused() throws Exception {
        final PlayerMock target = givenUserWithData("resetBusyAlpha");

        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final EssenceTreeNode command = new ResetDataCommand();
        command.setEssence(ess);
        this.answerAll(command, console, target);

        // The backup this sender confirmed is the one being written; a fresh start would either queue behind it or
        // race it into the same folder.
        this.drainConsole();
        drive(command, console, target.getName());
        final String answered = this.drainConsole();

        assertFalse(answered.toLowerCase(java.util.Locale.ENGLISH).contains("step 1/"),
            "a second /resetdata started a fresh sequence while the first reset's backup was still being written: the"
                + " sender was asked to confirm the whole erasure again instead of being told that the reset they"
                + " already confirmed is in flight. Said: [" + answered + "]");
        assertTrue(answered.toLowerCase(java.util.Locale.ENGLISH).contains("still being written"),
            "the second /resetdata was answered with [" + answered + "], which neither starts nothing nor says the"
                + " backup in flight is why: the refusal has to name what is happening, or the sender reads it as a"
                + " command that did nothing for no reason");
    }

    /** A backup the disk refuses clears nothing, and the data is still there and readable afterwards. */
    @Test
    public void aRefusedBackupLeavesTheDataReadable() throws Exception {
        final PlayerMock target = givenUserWithData("resetRefusedBravo");
        final User targetUser = ess.getUser(target);
        final int homesBefore = targetUser.getHomes().size();
        final BigDecimal moneyBefore = targetUser.getMoney();
        assertTrue(homesBefore > 0 && moneyBefore.signum() > 0,
            "the fixture did not give " + target.getName() + " a home and a balance, so 'still there' would prove"
                + " nothing");

        // A file where the backup folder belongs: the write cannot land, and the reason is the disk rather than a
        // stub of the save.
        final File blocked = new File(ess.getDataFolder(), BACKUP_FOLDER);
        Files.write(blocked.toPath(), "not a folder".getBytes(StandardCharsets.UTF_8));

        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final EssenceTreeNode command = new ResetDataCommand();
        command.setEssence(ess);
        this.answerAll(command, console, target);
        settleErase();
        final String answered = this.drainConsole();

        final User afterwards = ess.getUser(target.getUniqueId());
        assertEquals(homesBefore, afterwards.getHomes().size(),
            "the backup could not be written and the reset cleared the homes anyway: said [" + answered + "]");
        assertEquals(0, moneyBefore.compareTo(afterwards.getMoney()),
            "the backup could not be written and the reset took the balance anyway: said [" + answered + "]");
        assertTrue(answered.contains("Nothing was deleted"),
            "the sender was told [" + answered + "], which does not say that nothing was deleted after a backup the"
                + " disk refused");
    }

    /**
     * The log names the backup file the moment its write begins, before the erase, so an operator watching a reset
     * that hangs or that the disk refuses can see which file was being written. The folder is blocked by a file, so
     * the post-erase success line is never reached and the only line that can carry the path is the start-of-write
     * one.
     */
    @Test
    public void theStartOfTheBackupWriteIsLoggedWithTheTargetAndPath() throws Exception {
        final PlayerMock target = givenUserWithData("resetStartLogCharlie");
        final File blocked = new File(ess.getDataFolder(), BACKUP_FOLDER);
        Files.write(blocked.toPath(), "not a folder".getBytes(StandardCharsets.UTF_8));

        final List<LogRecord> records = new ArrayList<>();
        final Logger logger = Logger.getLogger(ess.getName());
        final Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        logger.addHandler(capture);
        try {
            final CommandSource console = new CommandSource(ess, server.getConsoleSender());
            final EssenceTreeNode command = new ResetDataCommand();
            command.setEssence(ess);
            this.answerAll(command, console, target);
            settleErase();
        } finally {
            logger.removeHandler(capture);
        }

        final String started = startedWriteLine(records);
        assertNotNull(started, "the backup write began and no INFO line saying which file was being written reached"
            + " the log; the only line that names a backup is written after the erase succeeds, which a write the"
            + " disk refuses never reaches. Records: " + records);
        assertTrue(started.contains(target.getName()) && started.contains(target.getUniqueId().toString()),
            "the start-of-write line [" + started + "] does not name " + target.getName() + " ("
                + target.getUniqueId() + "), the record being backed up");
        assertTrue(started.contains(blocked.getAbsolutePath() + File.separator + target.getUniqueId())
                && started.contains(".json"),
            "the start-of-write line [" + started + "] does not name the backup path being written under "
                + blocked.getAbsolutePath());
    }

    /** The INFO line that names the backup being written, or null when none reached the log. */
    private static String startedWriteLine(final List<LogRecord> records) {
        for (final LogRecord record : records) {
            if (Level.INFO.equals(record.getLevel())
                    && String.valueOf(record.getMessage()).contains(BACKUP_FOLDER)) {
                return String.valueOf(record.getMessage());
            }
        }
        return null;
    }

    /**
     * Waits for the erase a confirmed reset hands off: the backup is written on a worker and the clear comes back to the
     * primary thread as a scheduled task, so neither has happened when the last answer returns.
     */
    private static void settleErase() {
        TestTeardown.settleAsyncWork(server);
        server.getScheduler().performTicks(2L);
    }

    /**
     * Drives every answer of a named reset to its last step, which is the one that writes the backup.
     *
     * @param console the sender
     * @param target the player whose data the sequence erases
     */
    private void answerAll(final EssenceTreeNode command, final CommandSource console, final PlayerMock target) {
        final String prefix = target.getUniqueId().toString().substring(0, 8);
        drive(command, console, target.getName());
        drive(command, console, "reset");
        drive(command, console, target.getName());
        drive(command, console, "essence");
        drive(command, console, prefix);
        drive(command, console, "confirm");
    }

    /**
     * Drives one line of the sequence the way the dispatcher does, with the sender's own permissions live.
     *
     * @param command the node whose sequence is being driven
     * @param console the sender
     * @param argument the single argument
     */
    private static void drive(final EssenceTreeNode command, final CommandSource console, final String argument) {
        try {
            Essence.TESTING = false;
            command.run(console, "resetdata", new String[] {argument});
        } catch (final Exception refused) {
            throw new IllegalStateException("the sequence refused " + argument + ": " + refused.getMessage(), refused);
        } finally {
            Essence.TESTING = true;
        }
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

    /**
     * Adds a player with a home and a balance, so a reset has something to leave behind or take away.
     *
     * @param name the player's name
     * @return the player
     */
    private static PlayerMock givenUserWithData(final String name) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        drainOf(player);
        final User user = ess.getUser(player);
        user.setHome("home", new Location(server.getWorld("resetOrderWorld"), 1, 65, 1));
        user.setMoney(new BigDecimal("250"));
        return player;
    }

    /** Empties a player's queue so an earlier join notice is not read as part of the answer. */
    private static void drainOf(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // draining
        }
    }
}
