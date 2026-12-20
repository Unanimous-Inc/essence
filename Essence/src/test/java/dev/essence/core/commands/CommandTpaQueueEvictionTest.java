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
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Collection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the teleport-request queue's eviction when it reaches {@code tpa-max-requests} (default 5).
 * {@code User#requestTeleport} removes {@code keys.get(keys.size() - 1)} on overflow — the request that arrived
 * <em>last</em> among the pending ones — so the newest existing request is dropped while older ones are kept, the
 * opposite of every bounded queue. The requester whose request vanished was already told it was sent, so the sender
 * believes in a request the target does not hold. The case asserts the pending set, not the message.
 */
public class CommandTpaQueueEvictionTest {

    private static final int CAP = 5;

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("tpEvictWorld");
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

    @Test
    public void theOldestRequestIsEvictedAtTheCapNotTheNewest() {
        final User target = newUser("tpEvictTarget");

        final String[] requesters = {"tpEvictA", "tpEvictB", "tpEvictC", "tpEvictD", "tpEvictE", "tpEvictF"};
        for (final String name : requesters) {
            target.requestTeleport(newUser(name), false);
        }

        final Collection<String> pending = target.getPendingTpaKeys();
        assertEquals(CAP, pending.size(),
                "the queue holds exactly tpa-max-requests (" + CAP + ") after a sixth request");

        assertFalse(pending.contains("tpEvictA"),
                "the FIRST request (tpEvictA) is the one evicted at the cap; keeping it and dropping a newer one is "
                        + "backwards, and the reqA sender still believes a request it no longer has stands");
        for (final String name : new String[]{"tpEvictB", "tpEvictC", "tpEvictD", "tpEvictE", "tpEvictF"}) {
            assertTrue(pending.contains(name),
                    "the five most recent requesters survive, but the pending set lost " + name + ": " + pending);
        }
    }
}
