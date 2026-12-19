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
 * Covers {@code /eco give}'s sign: a negative amount is a take by another name, and {@code Commandeco}'s give
 * branch runs {@code player.giveMoney(amount, …)} with it unchanged, so {@code /eco give Steve -5} <em>reduces</em>
 * Steve's stored balance by five — and does so without the minimum-balance floor the take branch enforces. The case
 * reads the stored balance before and after, not just the refusal, so a fix that refuses with the wrong shape or
 * refuses after writing is still caught.
 */
public class CommandEcoGiveNegativeTest {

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
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        return user;
    }

    private static void eco(final String... args) throws Exception {
        final Commandeco command = new Commandeco();
        command.setEssence(ess);
        command.run(server, new CommandSource(ess, server.getConsoleSender()), "eco", args);
    }

    @Test
    public void aNegativeGiveIsRefusedAndLeavesTheBalanceUnchanged() throws Exception {
        final User receiver = newUser("ecogivneg");
        receiver.setMoney(new BigDecimal("25"));
        final BigDecimal before = receiver.getMoney();

        assertThrows(NotEnoughArgumentsException.class, () -> eco("give", receiver.getName(), "-5"),
                "a negative give is a take by another name, so /eco give Steve -5 is refused as a wrong-argument "
                        + "shape rather than silently debiting Steve");

        assertEquals(0, receiver.getMoney().compareTo(before),
                "the refused /eco give -5 changed the stored balance from " + before + " to " + receiver.getMoney()
                        + ": the sign has to be refused before giveMoney writes");
        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("25")),
                "the balance stays at the 25 it started with");
    }

    /** The control: a positive give still credits the receiver. */
    @Test
    public void aPositiveGiveCreditsTheReceiver() throws Exception {
        final User receiver = newUser("ecogivok");
        receiver.setMoney(new BigDecimal("25"));

        eco("give", receiver.getName(), "5");

        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("30")),
                "/eco give Steve 5 must still add five to the stored balance; only the sign below zero is refused");
    }
}
