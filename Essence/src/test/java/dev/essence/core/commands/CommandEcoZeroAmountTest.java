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

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.MaxMoneyException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the refusals {@code /eco} used to swallow: a zero amount, and a balance whose file will not keep it.
 *
 * <p>Both stores refuse a zero amount by returning before any state changes, and nothing on the command path said so:
 * the sender got no line at all, which is what a command that never ran looks like. That answer belongs to the command
 * rather than to each selected player, so a selector of several names still reads one line.</p>
 *
 * <p>A file that refuses a balance is a different answer: it belongs to the one account that could not be written, and
 * the rest of the selector still has to be written, so a run that stops at the first refusal leaves the names behind it
 * with their old balance and nothing said about them.</p>
 */
public class CommandEcoZeroAmountTest {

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
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A zero give moves nothing and says so once, however many names the selector matched. */
    @Test
    public void aZeroGiveAnswersOnce() throws MaxMoneyException {
        final PlayerMock first = server.addPlayer("zeroGiveOne");
        final PlayerMock second = server.addPlayer("zeroGiveTwo");
        final User firstUser = ess.getUser(first);
        final User secondUser = ess.getUser(second);
        firstUser.setMoney(new BigDecimal("500"));
        secondUser.setMoney(new BigDecimal("700"));
        drainConsole();

        runEco("give", "0");

        assertEquals(0, new BigDecimal("500").compareTo(firstUser.getMoney()),
            "the zero give moved the first player's balance, so the case is not about a no-op");
        assertEquals(0, new BigDecimal("700").compareTo(secondUser.getMoney()),
            "the zero give moved the second player's balance, so the case is not about a no-op");
        final List<String> told = console();
        assertFalse(told.isEmpty(),
            "the sender is told nothing at all after '/eco give * 0' with two players in the selector: no balance moved "
                + "and no line says why, which is what a command that never ran looks like - so the operator runs it "
                + "again with a real amount and hopes");
        assertEquals(1, told.size(),
            "the zero-amount answer belongs to the command and not to each selected player, and the sender read "
                + told.size() + " lines: " + told);
    }

    /** A zero take moves nothing and says so once, however many names the selector matched. */
    @Test
    public void aZeroTakeAnswersOnce() throws MaxMoneyException {
        final PlayerMock first = server.addPlayer("zeroTakeOne");
        final PlayerMock second = server.addPlayer("zeroTakeTwo");
        final User firstUser = ess.getUser(first);
        final User secondUser = ess.getUser(second);
        firstUser.setMoney(new BigDecimal("500"));
        secondUser.setMoney(new BigDecimal("700"));
        drainConsole();

        runEco("take", "0");

        assertEquals(0, new BigDecimal("500").compareTo(firstUser.getMoney()),
            "the zero take moved the first player's balance, so the case is not about a no-op");
        assertEquals(0, new BigDecimal("700").compareTo(secondUser.getMoney()),
            "the zero take moved the second player's balance, so the case is not about a no-op");
        final List<String> told = console();
        assertFalse(told.isEmpty(),
            "the sender is told nothing at all after '/eco take * 0' with two players in the selector: no balance moved "
                + "and no line says why, which is what a command that never ran looks like - so the operator runs it "
                + "again with a real amount and hopes");
        assertEquals(1, told.size(),
            "the zero-amount answer belongs to the command and not to each selected player, and the sender read "
                + told.size() + " lines: " + told);
    }

    /**
     * A balance the file refuses is answered for its own name, and the selector goes on to the next account.
     *
     * <p>The selector walks the server's own online order, so this case reads that order and blocks the file of the
     * account it reaches first: the second of its two players is the one that has to be written after the refusal.
     * Nothing here depends on the order the players joined in.</p>
     */
    @Test
    public void aSetTheFileRefusesAnswersForThatNameAndKeepsGoing() throws Exception {
        server.addPlayer("setRefusedOne");
        server.addPlayer("setRefusedTwo");
        final List<User> walked = new ArrayList<>();
        for (final User online : ess.getOnlineUsers()) {
            if ("setRefusedOne".equals(online.getName()) || "setRefusedTwo".equals(online.getName())) {
                walked.add(online);
            }
        }
        assertEquals(2, walked.size(),
            "the selector does not see both accounts this case made, so nothing below is about a selection: " + walked);
        final User refused = walked.get(0);
        final User written = walked.get(1);
        final BigDecimal refusedBefore = refused.getMoney();
        final File refusedFile = userFile(refused.getConfigUUID());
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!refusedFile.exists() || refusedFile.delete(),
            "the file under test could not be removed: " + refusedFile);
        assertTrue(refusedFile.mkdirs(), "a directory could not be created where the file was: " + refusedFile);
        try {
            drainConsole();
            assertTrue(server.dispatchCommand(server.getConsoleSender(), "eco set * 1000"),
                "/eco set did not dispatch to the plugin at all, so this case proves nothing");

            final List<String> told = console();
            assertTrue(names(told, refused.getName()),
                "the sender is told nothing that names " + refused.getName() + " after '/eco set * 1000' where that "
                    + "account's file refused the write, and read " + told + ": the answer names no account, so an "
                    + "operator running the command over a selector cannot tell whose balance was left alone");
            assertEquals(0, written.getMoney().compareTo(new BigDecimal("1000")),
                "the account the selector reached after the refused one has " + written.getMoney() + " rather than 1000: "
                    + "the refusal ended the run, so every name behind it kept its old balance with nothing said");
            assertEquals(0, refused.getMoney().compareTo(refusedBefore),
                "the account whose file refused the write moved anyway: " + refused.getName() + " reads "
                    + refused.getMoney() + " rather than " + refusedBefore);
        } finally {
            EssenceConfiguration.flushPendingWrites();
            refusedFile.delete();
        }
    }

    /** Whether any line the sender read names this account. */
    private static boolean names(final List<String> lines, final String name) {
        for (final String line : lines) {
            if (line.contains(name)) {
                return true;
            }
        }
        return false;
    }

    /** Where a user with this UUID keeps their file. */
    private static File userFile(final UUID id) {
        return new File(new File(ess.getDataFolder(), "userdata"), id + ".yml");
    }

    /**
     * Drives the command the way an operator does, through the dispatcher, because the answer under test is the line the
     * dispatcher sends for a refused amount: calling {@code Commandeco#run} directly throws the refusal at the caller
     * instead of answering the sender, so the case would never read what this class is about.
     */
    private static void runEco(final String subcommand, final String amount) {
        assertTrue(server.dispatchCommand(server.getConsoleSender(), "eco " + subcommand + " * " + amount),
            "/eco " + subcommand + " did not dispatch to the plugin at all, so this case proves nothing");
    }

    /** Empties what the plugin announced at load, so a case reads only what its own command sent. */
    private static void drainConsole() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        while (target.nextMessage() != null) {
            continue;
        }
    }

    private static List<String> console() {
        final MessageTarget target = (MessageTarget) server.getConsoleSender();
        final List<String> messages = new ArrayList<>();
        String next = target.nextMessage();
        while (next != null) {
            messages.add(next);
            next = target.nextMessage();
        }
        return messages;
    }
}
