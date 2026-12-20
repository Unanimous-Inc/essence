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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins where a configuration serialises its holder.
 *
 * <p>The snapshot - the serialisation of the holder into the node - has to run on the server's primary thread,
 * because that is the thread that mutates the holder and a holder's {@code Map} fields are iterated while they are
 * serialised. The write has to stay on the configuration's own queue, because a save must not stall the server on
 * disk I/O.</p>
 *
 * <p>The property is asserted rather than the {@code ConcurrentModificationException} it prevents: that exception
 * needs two threads to collide at the right microsecond and never reproduced on demand, while "which thread ran the
 * hook" is exact, fails against the previous shape for the right reason, and cannot flake. A save asked for from
 * another thread runs its snapshot through the scheduler, so these tests tick it as a server would.</p>
 */
public class SaveSnapshotThreadTest {

    private static ServerMock server;
    private static Thread primaryThread;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        primaryThread = Thread.currentThread();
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
    public void aSaveFromAnotherThreadSerialisesOnThePrimaryThread(@TempDir final Path folder) throws Exception {
        final EssenceConfiguration config = new EssenceConfiguration(new File(folder.toFile(), "snapshot.yml"));
        config.load();
        final AtomicReference<Thread> serialisedOn = new AtomicReference<>();
        config.setSaveHook(() -> serialisedOn.set(Thread.currentThread()));

        final Thread worker = new Thread(config::save, "off-thread-save");
        worker.start();
        awaitSerialisation(serialisedOn, worker);

        assertEquals(primaryThread, serialisedOn.get(),
                "the holder was serialised on the thread that called save(), so a join or quit save running on the"
                        + " async pool iterates the maps /sethome is writing, which throws a"
                        + " ConcurrentModificationException inside the write and loses the save");
    }

    @Test
    public void aBlockingSaveFromAnotherThreadStillWritesTheFile(@TempDir final Path folder) throws Exception {
        final File file = new File(folder.toFile(), "blocking.yml");
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();
        final AtomicReference<Thread> serialisedOn = new AtomicReference<>();
        config.setSaveHook(() -> serialisedOn.set(Thread.currentThread()));
        config.setProperty("marker", "written");

        final Thread worker = new Thread(config::blockingSave, "off-thread-blocking-save");
        worker.start();
        awaitSerialisation(serialisedOn, worker);

        assertEquals(primaryThread, serialisedOn.get(),
                "a blocking save from another thread must still take its snapshot on the primary thread");
        EssenceConfiguration.flushPendingWrites();
        assertTrue(file.isFile(), "the write queue never received the snapshot, so the save was dropped");
    }

    @Test
    public void theQueuedWriteCarriesTheSnapshotRatherThanTheLiveNode(@TempDir final Path folder) throws Exception {
        final File file = new File(folder.toFile(), "queued.yml");
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();
        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            config.setProperty("marker", "first");
            config.save();
            // Written after the save was asked for and before the queue runs it: a write that reads the live node
            // carries this value instead of the snapshot.
            config.setProperty("marker", "second");
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }

        final EssenceConfiguration written = new EssenceConfiguration(file);
        written.load();
        assertEquals("first", written.getString("marker", ""),
                "the queued write read the configuration node after save() returned, so two threads can reach that"
                        + " node at once and a save can carry data the caller changed after asking for it");
    }

    /**
     * Occupies the queue every scheduled configuration write runs on, so a write scheduled by a call in this thread
     * stays queued until {@link HeldWriteQueue#release()}.
     *
     * @return the holder, which must be released in a finally block
     */
    private static HeldWriteQueue holdTheWriteQueue() throws InterruptedException {
        final HeldWriteQueue held = new HeldWriteQueue();
        EssenceConfiguration.getExecutor().submit(held);
        assertTrue(held.started.await(10L, TimeUnit.SECONDS),
                "the write queue never started the task that holds it, so the ordering under test cannot be set up");
        return held;
    }

    /** Holds the write queue until released, and gives up after ten seconds so a failing test cannot wedge it. */
    private static final class HeldWriteQueue implements Runnable {
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public void run() {
            this.started.countDown();
            try {
                this.release.await(10L, TimeUnit.SECONDS);
            } catch (final InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        void release() {
            this.release.countDown();
        }
    }

    /** Ticks the scheduler while the worker waits, exactly as a running server would run the snapshot task. */
    private static void awaitSerialisation(final AtomicReference<Thread> serialisedOn, final Thread worker)
            throws InterruptedException {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (serialisedOn.get() == null && System.currentTimeMillis() < deadline) {
            server.getScheduler().performTicks(1L);
            Thread.sleep(2L);
        }
        worker.join(5000L);
    }
}
