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

import dev.essence.core.Bounties;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /bounty <player> <amount>} only checked {@code args.length < 2}, so {@code /bounty alex 100 please} posted the
 * pool and debited the sender while the trailing word vanished: the sender believes the line was read whole.
 *
 * <p>The command takes a player and an amount and nothing else, so a third word is its own usage refusal: nothing is
 * posted and nothing leaves the sender's balance.</p>
 */
public class BountyTrailingArgumentTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("bountyTrailingWorld");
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
        drainMessages(player);
        return user;
    }

    private static void bounty(final User sender, final String... args) throws Exception {
        final Commandbounty command = new Commandbounty();
        command.setEssence(ess);
        command.run(server, sender, "bounty", args);
    }

    private static BigDecimal poolFor(final String target) {
        for (final Bounties.Entry entry : ess.getBounties().top()) {
            if (entry.getTarget().equalsIgnoreCase(target)) {
                return entry.getTotal();
            }
        }
        return null;
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
    }

    @Test
    public void aTrailingWordAfterTheAmountIsRefusedRatherThanDropped() throws Exception {
        final User sender = newUser("bountyTrailingSender");
        final User target = newUser("bountyTrailingTarget");
        sender.setMoney(new BigDecimal("100"));

        assertThrows(NotEnoughArgumentsException.class,
                () -> bounty(sender, target.getName(), "100", "please"),
                "/bounty " + target.getName() + " 100 please was accepted: the trailing word was dropped while the "
                        + "pool was posted and the sender debited, so the sender believes the whole line was read");
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")),
                "the refused line still debited the sender: their balance reads " + sender.getMoney()
                        + " rather than 100");
        assertNull(poolFor(target.getName()),
                "the refused line still posted a pool on " + target.getName() + ": " + poolFor(target.getName()));
    }
}
