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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins that a reset refused while another is in flight says how long the first one has been running, and that the
 * figure is measured from the marker rather than written into the sentence.
 *
 * <p>A person who typed the command twice needs to know whether to wait a moment or come back later, and a sentence
 * that only says "still being written" reads the same at forty milliseconds and at forty minutes. The second case
 * drives the reader with two different spans, which a constant cannot answer differently.
 */
public class ResetDataInFlightElapsedTest {

    private static final String BACKUP_FOLDER = "reset-backups";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("resetElapsedWorld");
    }

    @AfterAll
    public static void tearDown() {
        clearBackups();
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
        TestTeardown.settleAsyncWork(server);
        server.getScheduler().performTicks(2L);
        clearBackups();
    }

    /** The refusal names how long ago the reset that is being written started. */
    @Test
    public void theRefusalNamesHowLongTheResetHasBeenRunning() throws Exception {
        final PlayerMock target = server.addPlayer("resetElapsedAlpha");
        final User user = ess.getUser(target);
        drainOf(target);
        user.setHome("home", new Location(server.getWorld("resetElapsedWorld"), 1, 65, 1));
        user.setMoney(new BigDecimal("250"));

        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final EssenceTreeNode command = new ResetDataCommand();
        command.setEssence(ess);
        this.answerAll(command, console, target);
        drainConsole();

        drive(command, console, target.getName());
        final String said = drainConsole();

        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("still being written"),
            "the second /resetdata was answered with [" + said + "], which does not say that a reset is already being "
                + "written");
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("seconds ago"),
            "the refusal read [" + said + "], which says a reset is being written but not since when: a person who "
                + "typed the command twice cannot tell a wait of a moment from a server that is stuck, and the line "
                + "has to name how long ago the first reset started");
    }

    /** A second operator resetting the same player while the first backup is being written is refused too. */
    @Test
    public void aSecondOperatorResettingTheSamePlayerIsRefused() throws Exception {
        final PlayerMock target = server.addPlayer("resetGuardShared");
        final User user = ess.getUser(target);
        drainOf(target);
        user.setHome("home", new Location(server.getWorld("resetElapsedWorld"), 1, 65, 1));
        user.setMoney(new BigDecimal("250"));

        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final EssenceTreeNode command = new ResetDataCommand();
        command.setEssence(ess);
        this.answerAll(command, console, target);
        drainConsole();

        final PlayerMock second = server.addPlayer("resetGuardOperator");
        second.addAttachment(ess, "essence.essence.resetdata.others", true);
        second.addAttachment(ess, "essence.essence.resetdata", true);
        drainOf(second);
        final CommandSource secondSource = new CommandSource(ess, second);

        drive(command, secondSource, target.getName());
        final String said = drainOf(second);

        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("still being written"),
                "the second operator's reset of the same player was not refused while the first backup was still "
                        + "being written: " + said);
        assertTrue(said.contains(target.getName()),
                "the refusal did not name the player whose reset was being written, so the operator cannot tell which "
                        + "reset blocked theirs: " + said);
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("seconds ago"),
                "the refusal did not say how long the first reset had been running: " + said);
    }

    /** A different player can still be reset from the same sender while one backup is being written. */
    @Test
    public void aDifferentPlayerFromTheSameSenderIsNotRefused() throws Exception {
        final PlayerMock first = server.addPlayer("resetGuardFirst");
        final PlayerMock second = server.addPlayer("resetGuardSecond");
        final User firstUser = ess.getUser(first);
        drainOf(first);
        drainOf(second);
        firstUser.setMoney(new BigDecimal("250"));

        final CommandSource console = new CommandSource(ess, server.getConsoleSender());
        final EssenceTreeNode command = new ResetDataCommand();
        command.setEssence(ess);
        this.answerAll(command, console, first);
        drainConsole();

        drive(command, console, second.getName());
        final String said = drainConsole();
        assertFalse(said.toLowerCase(java.util.Locale.ENGLISH).contains("still being written"),
                "a reset of a different player was refused because another player's backup was still being written: "
                        + said);
        assertTrue(said.contains("step 1/5"),
                "the reset of a different player did not start its first step, so the guard refused the wrong "
                        + "target: " + said);
    }

    /** The figure in that sentence is read from the marker's start, so two spans cannot answer the same. */
    @Test
    public void theElapsedFigureIsMeasuredFromTheStartItWasGiven() {
        final String justStarted = elapsedFigure(1000L, 1000L + 1500L);
        final String overAMinute = elapsedFigure(1000L, 1000L + 61500L);

        assertTrue(justStarted.equals("1"),
            "a reset that started 1.5 seconds ago was reported as [" + justStarted + "] seconds, so the figure is not "
                + "counted from the marker's start");
        assertTrue(overAMinute.equals("61"),
            "a reset that started 61.5 seconds ago was reported as [" + overAMinute + "] rather than 61, which a "
                + "figure counted from the marker's start cannot be: the sentence is carrying a constant");
    }

    /**
     * Reads the command's own elapsed-time figure for a start and a now the case chooses.
     *
     * @param startedAt when the reset started, in epoch milliseconds
     * @param now the moment the refusal is written, in epoch milliseconds
     * @return the figure as the command would put it into the sentence
     */
    private static String elapsedFigure(final long startedAt, final long now) {
        final Method reader;
        try {
            reader = ResetDataCommand.class.getDeclaredMethod("elapsedSeconds", long.class, long.class);
        } catch (final NoSuchMethodException absent) {
            fail("the command has no elapsed-time reader to give the refusal a figure, so the sentence cannot say how "
                + "long the reset has been running: " + absent.getMessage());
            return null;
        }
        reader.setAccessible(true);
        try {
            return String.valueOf(reader.invoke(null, Long.valueOf(startedAt), Long.valueOf(now)));
        } catch (final IllegalAccessException | InvocationTargetException refused) {
            throw new IllegalStateException("the elapsed-time reader could not be called: " + refused.getMessage(),
                refused);
        }
    }

    /**
     * Drives every answer of a named reset to its last step, which is the one that starts the write.
     *
     * @param command the node whose sequence is being driven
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

    /** Empties a player's queue so an earlier join notice is not read as part of the answer, and answers what was in it. */
    private static String drainOf(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(org.bukkit.ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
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
}
