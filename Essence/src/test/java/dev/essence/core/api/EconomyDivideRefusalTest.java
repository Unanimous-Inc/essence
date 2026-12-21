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
package dev.essence.core.api;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code Economy.divide(String, BigDecimal)} divides with {@code MathContext.DECIMAL128}, and a divisor of zero throws
 * the {@code ArithmeticException} the JDK names for that family — the method declares it, and so do the other
 * value-taking overloads beside it.
 *
 * <p>{@code Economy.divide(String, double)} was the one that caught it and wrote a {@code WARNING}, returning as if the
 * balance had been divided: a plugin author who called it read a normal return, a player saw their balance unchanged,
 * and the only record of the failure was a log line the caller cannot read. This is the reachable member of the six
 * catches in the shim — a divisor of zero is an input any caller can pass.</p>
 */
public class EconomyDivideRefusalTest {

    private static final BigDecimal BALANCE = new BigDecimal("100");
    private static final String HOLDER = "ecoDivideRefused";
    private static final String CONTROL = "ecoDivideWorks";

    private static ServerMock server;
    private static Essence ess;

    /** Loads the plugin once for the class; the shim keeps its own static reference to it. */
    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("ecoDivideWorld");
    }

    /** Settles the work a join or a save hands to the pool, then unloads the plugin. */
    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A zero divisor throws at the caller instead of returning, and the balance it did not divide stays whole. */
    @Test
    public void aDivideByZeroIsReportedToTheCallerRatherThanLogged() throws Throwable {
        final User holder = funded(HOLDER);

        assertThrows(ArithmeticException.class, () -> Economy.divide(HOLDER, 0.0),
                "dividing a balance by zero returned normally: the ArithmeticException DECIMAL128 raises was caught and "
                        + "written to a WARNING, so the plugin that asked for the division was told the balance had been "
                        + "divided and the player's money was silently left where it was");

        assertEquals(0, holder.getMoney().compareTo(BALANCE),
                "the refused division moved the balance to " + holder.getMoney() + " in memory while its record was "
                        + "never written, and it reads as whole until the next start");
    }

    /** The control: a division that works still divides, so a fix that refused all of them cannot pass. */
    @Test
    public void aDivideThatWorksStillHalvesTheBalance() throws Throwable {
        final User control = funded(CONTROL);

        Economy.divide(CONTROL, 2.0);

        assertEquals(0, control.getMoney().compareTo(new BigDecimal("50")),
                "the control case divided 100 by 2 and reads " + control.getMoney()
                        + ", so a fix that refused every division would pass the case above");
    }

    /** A player holding {@link #BALANCE}, with the join flow's own writes settled before the balance is set. */
    private static User funded(final String name) throws Exception {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow to finish");
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        user.setMoney(BALANCE);
        return user;
    }
}
