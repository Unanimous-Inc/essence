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
 * Pins that a queued save marshals its holder under the monitor a write-through takes.
 *
 * <p>{@link EssenceConfiguration#writeNow()} runs the save hook and copies the node inside {@code synchronized
 * (this.loader)}. The queued path - {@code save()}, {@code blockingSave()} and everything that reaches {@code
 * delaySave()} - runs the same hook and the same {@code copy()} <em>outside</em> it, so the two can marshal one
 * configuration at once: the copy walks the node's children while the other thread's hook writes them, which throws
 * {@code ConcurrentModificationException} and loses whichever write arrived second. That is the same collision {@code
 * WriteNowMonitorTest} pins between two write-throughs, and it is still open between a write-through and a queued
 * save of the same file.</p>
 *
 * <p>As in that case the property is asserted rather than the exception: "two hooks at once" is exact and cannot
 * flake, while the collision needs two threads to meet at one microsecond.</p>
 */
public class SaveQueueMonitorTest {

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
        EssenceConfiguration.setPrimaryThreadOwner(ess);
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aWriteThroughWaitsForTheQueuedSaveMidMarshal(@TempDir final Path folder) throws Exception {
        final File file = new File(folder.toFile(), "queued.yml");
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

        final AtomicReference<Exception> refused = new AtomicReference<>();
        // No plugin to hop to: the queued snapshot is taken on the thread that asked for the save, which is how a save
        // asked for while the plugin is being disabled is taken. It puts both marshals in the same window.
        EssenceConfiguration.setPrimaryThreadOwner(null);
        try {
            final Thread queued = new Thread(config::save, "queued-save");
            queued.start();
            assertTrue(firstEntered.await(5L, TimeUnit.SECONDS),
                    "the queued save never marshalled, so nothing here bites");
            final Thread writeThrough = new Thread(() -> {
                try {
                    config.writeNow();
                } catch (final Exception failure) {
                    refused.set(failure);
                }
            }, "write-through");
            writeThrough.start();

            final boolean marshalledAlongside = secondEntered.await(2L, TimeUnit.SECONDS);
            release.countDown();
            queued.join(10000L);
            writeThrough.join(10000L);

            assertFalse(marshalledAlongside,
                    "a write-through marshalled the same configuration while a queued save was still in its hook: the"
                            + " queued copy walks the node's children while the other thread's hook writes them, throws"
                            + " ConcurrentModificationException inside the write path and loses whichever write arrived"
                            + " second");
            assertNull(refused.get(), "the write-through was refused: " + refused.get());
            assertEquals(0, marshalling.get(), "both hooks have to be done with the marshalling by the end");
        } finally {
            EssenceConfiguration.setPrimaryThreadOwner(ess);
            EssenceConfiguration.flushPendingWrites();
        }
    }
}
