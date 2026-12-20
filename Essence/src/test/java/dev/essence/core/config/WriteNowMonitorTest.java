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
package dev.essence.core.config;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that one configuration marshals its holder on one thread at a time.
 *
 * <p>{@link EssenceConfiguration#writeNow()} runs the save hook — the serialisation of a holder into the node the file
 * is written from — and then takes the file's monitor to write. The hook ran <em>outside</em> that monitor, so two
 * {@code writeNow()} calls on one user file could marshal at the same time: {@code /essence homes delete} walks every
 * user on the async pool while a join flow rewrites the same player's file, and the two land in
 * {@code configurationNode.copy()} together. That is the {@code ConcurrentModificationException} the home suite
 * reports from a harness wait, and it costs the write that lost the race.</p>
 *
 * <p>As {@code SaveSnapshotThreadTest} does for the queued path, the property is asserted rather than the exception it
 * prevents: "two hooks at once" is exact and cannot flake, while the collision itself needs two threads to meet at one
 * microsecond.</p>
 */
public class WriteNowMonitorTest {

    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aWriteWaitsForTheMarshallingAlreadyInFlight(@TempDir final Path folder) throws Exception {
        final File file = new File(folder.toFile(), "monitor.yml");
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();

        final AtomicInteger calls = new AtomicInteger();
        final AtomicInteger marshalling = new AtomicInteger();
        final CountDownLatch firstEntered = new CountDownLatch(1);
        final CountDownLatch secondEntered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        config.setSaveHook(() -> {
            final boolean firstThrough = calls.incrementAndGet() == 1;
            marshalling.incrementAndGet();
            (firstThrough ? firstEntered : secondEntered).countDown();
            try {
                release.await(5L, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            marshalling.decrementAndGet();
        });

        final AtomicReference<Exception> firstFailure = new AtomicReference<>();
        final AtomicReference<Exception> secondFailure = new AtomicReference<>();
        final Thread first = new Thread(() -> firstFailure.set(writeNow(config)), "write-now-first");
        first.start();
        assertTrue(firstEntered.await(5L, TimeUnit.SECONDS), "the first write never marshalled, so nothing here bites");
        final Thread second = new Thread(() -> secondFailure.set(writeNow(config)), "write-now-second");
        second.start();

        final boolean secondMarshalledAlongside = secondEntered.await(2L, TimeUnit.SECONDS);
        release.countDown();
        first.join(10000L);
        second.join(10000L);

        assertFalse(secondMarshalledAlongside,
                "a second write marshalled the same configuration while the first was still in its hook: a mass delete"
                        + " walking every user on the async pool meets a join flow rewriting that player's file inside"
                        + " configurationNode.copy(), throws ConcurrentModificationException and loses whichever write"
                        + " arrived second");
        assertNull(firstFailure.get(), "the first write was refused: " + firstFailure.get());
        assertNull(secondFailure.get(), "the second write was refused: " + secondFailure.get());
        assertEquals(0, marshalling.get(), "both hooks have to be done with the marshalling by the end");
    }

    private static Exception writeNow(final EssenceConfiguration config) {
        try {
            config.writeNow();
            return null;
        } catch (final Exception refused) {
            return refused;
        }
    }
}
