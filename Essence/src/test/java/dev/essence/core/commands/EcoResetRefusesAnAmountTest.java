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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /eco reset <player>} reads no amount, so a figure typed after the name used to be discarded in silence and
 * the account went to the starting balance: the operator saw the reset succeed and had no way to learn the 5000 they
 * typed was never the balance.
 *
 * <p>The shape the command accepts is the one its usage line names, so a reset carrying an amount has to be refused
 * with that usage and leave the balance where it was.</p>
 */
public class EcoResetRefusesAnAmountTest {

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

    /** A reset carrying an amount is refused with the usage line and moves no money. */
    @Test
    public void aResetWithAnAmountIsRefusedAndMovesNothing() throws Exception {
        final PlayerMock player = server.addPlayer("resetAmount");
        final User user = ess.getUser(player);
        final BigDecimal starting = ess.getSettings().getStartingBalance();
        final BigDecimal before = starting.add(new BigDecimal("5000"));
        user.setMoney(before);
        drainConsole();

        assertTrue(server.dispatchCommand(server.getConsoleSender(), "eco reset " + player.getName() + " 5000"),
            "/eco reset did not dispatch to the plugin at all, so this case proves nothing");

        assertEquals(0, before.compareTo(user.getMoney()),
            "'/eco reset " + player.getName() + " 5000' left the account at " + user.getMoney() + " rather than "
                + before + ": the figure the operator typed was discarded and the balance went to the starting "
                + "balance, which reads as the reset having honoured the amount");
        final List<String> told = console();
        assertTrue(namesResetShape(told),
            "the sender of '/eco reset " + player.getName() + " 5000' read " + told + ": no line names the reset "
                + "shape, so nothing tells the operator which argument was refused and they cannot tell whether the "
                + "amount took effect");
    }

    /** The control: a plain reset still sets the starting balance, so refusing the amount refuses no real reset. */
    @Test
    public void aPlainResetStillSetsTheStartingBalance() throws Exception {
        final PlayerMock player = server.addPlayer("resetPlain");
        final User user = ess.getUser(player);
        final BigDecimal starting = ess.getSettings().getStartingBalance();
        user.setMoney(starting.add(new BigDecimal("5000")));
        drainConsole();

        assertTrue(server.dispatchCommand(server.getConsoleSender(), "eco reset " + player.getName()),
            "/eco reset did not dispatch to the plugin at all, so this case proves nothing");

        assertEquals(0, starting.compareTo(user.getMoney()),
            "'/eco reset " + player.getName() + "' left the balance at " + user.getMoney() + " rather than the "
                + "starting balance " + starting + ": refusing an amount must not refuse the reset itself");
    }

    /** Whether any line the sender read names the reset shape the usage line publishes. */
    private static boolean namesResetShape(final List<String> lines) {
        for (final String line : lines) {
            if (line.replaceAll("§.", "").contains("reset <player>")) {
                return true;
            }
        }
        return false;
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
