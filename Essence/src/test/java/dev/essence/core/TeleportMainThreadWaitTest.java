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

import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * A teleport's dismount is handed to the server's main thread and waited for with no deadline: a caller on any other
 * thread - a plugin teleporting a player once an async lookup returns - blocks for good when that queued task never
 * runs, and the teleport's future never completes, so nobody is told anything and the caller's thread is gone.
 *
 * <p>The wait must have a deadline and must answer like every other teleport failure this class reports: the player
 * reads that the teleport did not happen, and the log names which travel hung.</p>
 */
public class TeleportMainThreadWaitTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        world = server.addSimpleWorld("wedgedWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static PlayerMock newPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        return player;
    }

    /**
     * The main thread here is this test thread, and it never ticks while the teleport is in flight, so the dismount
     * the teleport queued for the main thread never runs. A caller that waits for it must be released anyway, told
     * the teleport did not happen, and the log must say which travel hung.
     *
     * @throws Exception when the fixture itself fails: the case fails on its own assertions otherwise
     */
    @Test
    public void aTeleportWaitingOnAWedgedMainThreadAnswersInsteadOfWaitingForever() throws Exception {
        final PlayerMock traveller = newPlayer("wedgedTraveller");
        final User user = ess.getUser(traveller);
        assertTrue(ess.getSettings().isTeleportPassengerDismount(),
                "the case needs the dismount itself: with this off the teleport is refused outright and no task is ever"
                        + " handed to the main thread");
        assertFalse(ess.getSettings().isForcePassengerTeleport(),
                "the case needs the passenger taken off before the move rather than carried through it");

        final PlayerMock rider = server.addPlayer("wedgedRider");
        traveller.addPassenger(rider);
        assertTrue(traveller.hasPassengers(),
                "the case needs a passenger in the saddle: a traveller carrying nobody never asks the main thread to dismount");

        final List<LogRecord> severe = new CopyOnWriteArrayList<>();
        final Logger pluginLog = Logger.getLogger(ess.getName());
        final Handler capture = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                if (record.getLevel().intValue() >= Level.SEVERE.intValue()) {
                    severe.add(record);
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        pluginLog.addHandler(capture);

        final Location destination = world.getSpawnLocation().clone().add(8, 0, 8);
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        final AtomicReference<Throwable> escaped = new AtomicReference<>();
        final Thread caller = new Thread(() -> {
            try {
                user.getAsyncTeleport().now(destination, false, TeleportCause.COMMAND, future);
            } catch (final Throwable thrown) {
                escaped.set(thrown);
            }
        }, "plugin-caller");
        caller.start();

        try {
            final Boolean moved = future.get(30, TimeUnit.SECONDS);
            fail("the teleport answered " + moved + " although the main thread never ran the dismount it queued: "
                    + "the player was not moved and must not be told otherwise");
        } catch (final TimeoutException stuck) {
            fail("the teleport never answered: the caller is still blocked on a task the main thread never ran, so "
                    + "the player is never told the teleport did not happen and a plugin's own thread is gone for good");
        } catch (final ExecutionException answered) {
            final Throwable refusal = answered.getCause();
            assertNotNull(refusal, "the teleport failed without the reason a caller logs");
            assertTrue(refusal instanceof TranslatableException,
                    "the teleport failed with " + refusal + " instead of the refusal a player can read");
            assertEquals("teleportRefused", ((TranslatableException) refusal).getTlKey(),
                    "the player is told " + ((TranslatableException) refusal).getTlKey()
                            + " where the only true sentence for a teleport that did not happen is teleportRefused");
        } finally {
            pluginLog.removeHandler(capture);
        }

        caller.join(TimeUnit.SECONDS.toMillis(5));
        assertFalse(caller.isAlive(), "the caller thread never returned from a wait that had already been answered");
        assertNull(escaped.get(), "the caller thread threw out of the teleport instead of the future carrying the "
                + "answer a caller reads: " + escaped.get());

        boolean named = false;
        for (final LogRecord record : severe) {
            if (record.getMessage() != null && record.getMessage().contains("wedgedTraveller")) {
                named = true;
            }
        }
        assertTrue(named, "no SEVERE line named the traveller whose teleport hung, so an operator cannot tell which "
                + "travel stopped answering: " + severe);
    }
}
