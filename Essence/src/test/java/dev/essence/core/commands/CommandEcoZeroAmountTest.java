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
import dev.essence.legacy.api.MaxMoneyException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /eco give 0} and {@code /eco take 0} answer the sender instead of doing nothing quietly.
 *
 * <p>Both commands refuse a zero amount by returning from the store before any state changes, and nothing on the
 * command path says so: the sender gets no line at all, which is what a command that never ran looks like. The answer
 * belongs to the command rather than to each selected player, so a selector of several names still reads one line.</p>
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
