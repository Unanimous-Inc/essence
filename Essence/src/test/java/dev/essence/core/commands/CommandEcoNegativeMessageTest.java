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
import dev.essence.legacy.api.TranslatableException;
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
 * Covers the message {@code /eco} answers a negative amount with. The strict amount parser strips the sign and then
 * refuses the leftover {@code -} as an unknown unit, so {@code /eco give Steve -5} answered
 * <em>"Invalid Modifier."</em> — a confusing refusal on a money command. The refusal should name the real problem:
 * the amount must not be negative. No balance moves either way; this unit changes only the message.
 */
public class CommandEcoNegativeMessageTest {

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
    public void aNegativeGiveNamesTheRealProblem() throws Exception {
        final User receiver = newUser("econegmsg");
        receiver.setMoney(new BigDecimal("25"));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> eco("give", receiver.getName(), "-5"),
                "/eco give Steve -5 has to be refused; it should not reach giveMoney");

        assertEquals("ecoAmountNegative", thrown.getTlKey(),
                "a negative amount answers with its own key, not the strict parser's 'invalidModifier' for the "
                        + "leftover '-' sign: the admin has to read that the amount must not be negative");
        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("25")),
                "the refused amount moves no money");
    }

    /** The control: a positive give still credits and is not caught by the negative check. */
    @Test
    public void aPositiveGiveStillCredits() throws Exception {
        final User receiver = newUser("econegok");
        receiver.setMoney(new BigDecimal("25"));

        eco("give", receiver.getName(), "5");

        assertEquals(0, receiver.getMoney().compareTo(new BigDecimal("30")),
                "/eco give Steve 5 must still add five; only a negative amount gets the new message");
    }
}
