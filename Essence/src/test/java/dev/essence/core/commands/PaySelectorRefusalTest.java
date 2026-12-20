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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /pay} answers for every name in a selector, not just up to the first refusal.
 *
 * <p>The command walks the selector through {@code loopOfflinePlayersConsumer} and its consumer rethrows every failure,
 * so the first target the payer cannot cover ends the run: the names after it are neither paid nor answered. A sender
 * reading one refusal line for three names cannot tell whether two were refused or two were never looked
 * at.</p>
 */
public class PaySelectorRefusalTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        // Set before the load, as every class in this module does: the enable path branches on it, and without it the
        // plugin's metrics registration fails the whole module rather than this one case.
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void restoreGate() {
        Essence.TESTING = true;
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A selector whose payer can cover one payment still answers for every target it did not pay. */
    @Test
    public void aRefusedTargetDoesNotEndTheSelection() throws Exception {
        final PlayerMock payerPlayer = server.addPlayer("selectorPayer");
        final User payer = ess.getUser(payerPlayer);
        payer.setMoney(new BigDecimal("150"));
        payerPlayer.addAttachment(ess, "essence.pay", true);
        payerPlayer.addAttachment(ess, "essence.pay.multiple", true);
        Essence.TESTING = false;
        drain(payerPlayer);

        final List<PlayerMock> targets = new ArrayList<>();
        for (final String name : new String[]{"selectorOne", "selectorTwo", "selectorThree"}) {
            targets.add(server.addPlayer(name));
        }

        assertTrue(server.dispatchCommand(payerPlayer, "pay * 100"),
            "/pay did not dispatch to the plugin at all, so this case proves nothing");

        int paid = 0;
        for (final PlayerMock target : targets) {
            if (ess.getUser(target).getMoney().signum() > 0) {
                paid++;
            }
        }
        assertEquals(1, paid,
            "the payer could cover exactly one payment of 100 and " + paid + " targets were credited, so this case is "
                + "not about a selector that ran out of money");
        assertEquals(0, new BigDecimal("50").compareTo(payer.getMoney()),
            "the payer's balance is " + payer.getMoney() + " rather than the 50 left by one payment of 100");

        final List<String> told = messages(payerPlayer);
        final int refusals = countContaining(told, "sufficient funds");
        assertEquals(2, refusals,
            "the payer is told about " + refusals + " of the two targets that could not be paid, and read " + told
                + ": the first refusal threw out of the selector's consumer and ended the run, so the names after it "
                + "were neither paid nor answered");
    }

    private static int countContaining(final List<String> messages, final String needle) {
        int count = 0;
        for (final String message : messages) {
            if (message != null && message.contains(needle)) {
                count++;
            }
        }
        return count;
    }

    private static void drain(final PlayerMock player) {
        while (player.nextMessage() != null) {
            continue;
        }
    }

    private static List<String> messages(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            messages.add(next);
            next = player.nextMessage();
        }
        return messages;
    }
}
