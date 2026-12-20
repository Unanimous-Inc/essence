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

import org.bukkit.entity.Player;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A killed player's bounty is claimed from the pool and then credited to the killer. When the killer is already at
 * {@code max-money} the credit is clamped to the cap, but the claim reply named the <em>full</em> bounty anyway — a
 * reply untrue about the balance the player can check. The reply must name the amount actually credited; the balance
 * itself is the state, the message is the claim under test.
 */
public class BountyClaimReplyTest {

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

    private static PlayerDeathEvent deathOf(final PlayerMock killer, final String deadName) {
        final PlayerDeathEvent event = Mockito.mock(PlayerDeathEvent.class);
        final Player dead = Mockito.mock(Player.class);
        Mockito.when(event.getEntity()).thenReturn(dead);
        Mockito.when(dead.getName()).thenReturn(deadName);
        Mockito.when(dead.getUniqueId()).thenReturn(UUID.randomUUID());
        Mockito.when(dead.getKiller()).thenReturn(killer);
        return event;
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    /** Matches a number regardless of the currency symbol and thousands/decimal separators around it. */
    private static String digits(final String text) {
        return text.replaceAll("[^0-9]", "");
    }

    @Test
    public void aCappedKillerIsToldOnlyWhatWasActuallyCredited() throws Exception {
        final PlayerMock killer = server.addPlayer("bountyCapKiller");
        final User killerUser = ess.getUser(killer);
        drain(killer);
        killerUser.setMoney(ess.getSettings().getMaxMoney().subtract(new BigDecimal("100")));
        ess.getBounties().add("bountyCapDead", new BigDecimal("5000"));

        new BountyListener(ess).onPlayerDeath(deathOf(killer, "bountyCapDead"));

        final String messages = drain(killer);
        assertTrue(digits(messages).contains("100"),
                "the claim reply must name the 100 that was actually credited; it named the full 5000 bounty the cap "
                        + "truncated, so the number in the message is a state the killer cannot find in their balance");
        assertEquals(0, killerUser.getMoney().compareTo(ess.getSettings().getMaxMoney()),
                "the killer is credited up to the cap");
    }

    /** The control: below the cap the full bounty is paid and named. */
    @Test
    public void anUncappedKillerIsToldTheFullBounty() throws Exception {
        final PlayerMock killer = server.addPlayer("bountyOkKiller");
        final User killerUser = ess.getUser(killer);
        drain(killer);
        killerUser.setMoney(BigDecimal.ZERO);
        ess.getBounties().add("bountyOkDead", new BigDecimal("5000"));

        new BountyListener(ess).onPlayerDeath(deathOf(killer, "bountyOkDead"));

        final String messages = drain(killer);
        assertTrue(digits(messages).contains("5000"),
                "an uncapped killer is told the full 5000 bounty");
        assertEquals(0, killerUser.getMoney().compareTo(new BigDecimal("5000")),
                "an uncapped killer receives the full bounty");
    }
}
