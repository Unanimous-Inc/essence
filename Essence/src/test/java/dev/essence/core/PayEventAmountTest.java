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
package dev.essence.core;

import dev.essence.api.v2.events.PreTransactionEvent;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code User#payUser} re-reads the amount a listener put into {@code PreTransactionEvent}.
 *
 * <p>The event's own javadoc says changing the amount "will not verify the requester actually has enough balance", and
 * {@code payUser} checked affordability before the event fired: a listener that raises the figure made the payer's debit
 * and the receiver's credit agree on money the payer never had. The amounts that reach the pair are the ones the event
 * hands back, re-checked, or the payment does not happen at all.</p>
 */
public class PayEventAmountTest {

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

    /** An event listener that rewrites the payment amount, as a shop or a tax plugin would. */
    public static class AmountSetter implements Listener {

        private final BigDecimal amount;

        public AmountSetter(final BigDecimal amount) {
            this.amount = amount;
        }

        @EventHandler(priority = EventPriority.NORMAL)
        public void onPreTransaction(final PreTransactionEvent event) {
            event.setAmount(this.amount);
        }
    }

    /** An amount raised past the payer's balance is refused, and neither half of the payment moves. */
    @Test
    public void anAmountRaisedPastThePayerIsRefused() throws Exception {
        final User payer = newUser("raisedPayer");
        final User receiver = newUser("raisedReceiver");
        payer.setMoney(new BigDecimal("100"));
        receiver.setMoney(BigDecimal.ZERO);
        final AmountSetter raiser = new AmountSetter(new BigDecimal("500"));
        server.getPluginManager().registerEvents(raiser, ess);

        Exception refused = null;
        try {
            payer.payUser(receiver, new BigDecimal("100"), UserBalanceUpdateEvent.Cause.COMMAND_PAY);
        } catch (final Exception ex) {
            refused = ex;
        } finally {
            HandlerList.unregisterAll(raiser);
        }

        assertEquals(0, new BigDecimal("100").compareTo(payer.getMoney()),
            "the payer's balance is " + payer.getMoney() + " rather than the 100 they had: the event raised the amount "
                + "to 500 after canAfford had checked the 100 the command asked for, and both halves of the payment then "
                + "used the raised figure - the payer is overdrawn by money the receiver kept");
        assertEquals(0, BigDecimal.ZERO.compareTo(receiver.getMoney()),
            "the receiver holds " + receiver.getMoney() + ": the credit used the raised amount too, so money that never "
                + "left the payer still arrived");
        assertTrue(refused instanceof ChargeException,
            "the payment was not refused with notEnoughMoney; what came back was " + refused);
    }

    /** An amount the event zeroes is refused rather than paid, and nobody is told a payment happened. */
    @Test
    public void anAmountZeroedByTheEventIsRefused() throws Exception {
        final User payer = newUser("zeroedPayer");
        final User receiver = newUser("zeroedReceiver");
        payer.setMoney(new BigDecimal("100"));
        receiver.setMoney(new BigDecimal("200"));
        final AmountSetter zeroer = new AmountSetter(BigDecimal.ZERO);
        server.getPluginManager().registerEvents(zeroer, ess);

        Exception refused = null;
        try {
            payer.payUser(receiver, new BigDecimal("100"), UserBalanceUpdateEvent.Cause.COMMAND_PAY);
        } catch (final Exception ex) {
            refused = ex;
        } finally {
            HandlerList.unregisterAll(zeroer);
        }

        assertEquals(0, new BigDecimal("100").compareTo(payer.getMoney()),
            "the payer's balance moved for a payment of nothing");
        assertEquals(0, new BigDecimal("200").compareTo(receiver.getMoney()),
            "the receiver's balance moved for a payment of nothing");
        assertNotNull(refused,
            "the payment went through on an amount of zero and the payer was told "
                + messages((PlayerMock) payer.getBase()) + ": the event set the amount to zero after payUser had refused "
                + "a non-positive one, so the entry check was about a different number from the one paid");
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        drain(player);
        return user;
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
