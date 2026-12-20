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

import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a reload does while a write to the same file is queued or in flight, for a configuration that keeps many
 * entries in one file — {@code jail.yml}, where {@code Jails#removeJail} removes a single cell rather than deleting the
 * file the way a warp delete removes its own.
 *
 * <p>The unreachable state the store has to survive is the one {@code ModerationCommandsTest}'s jail teardown fell
 * into: the delete is in the queued write and a reload runs before that write replaces the file, so the reload parses
 * the file the delete has not reached and rebuilds the store from it. On a server the same ordering is an admin
 * running {@code /essence reload} while a save is in flight and reading the previous file back.</p>
 *
 * <p>The write is kept from running by holding the file's own monitor, which {@link ConfigurationSaveTask} takes
 * before it writes and which {@link EssenceConfiguration#load()} takes before it parses, so no test here races the
 * executor thread or sleeps.</p>
 */
public class ConfigReloadRaceTest {

    private static ServerMock server;
    private static World world;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("reloadWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @Test
    public void aReloadDoesNotReadTheFileWhileAWriteIsStillInFlight(@TempDir final Path folder) throws Exception {
        final EssenceConfiguration config = this.store(folder);
        config.setProperty("jails.cell", this.at(1.5, 70.0, 1.5));
        EssenceConfiguration.flushPendingWrites();
        assertTrue(config.hasProperty("jails.cell"),
                "the store never wrote the cell to the file, so the delete below has nothing to be undone by and this test proves nothing");

        final HeldFileMonitor held = holdTheFileMonitor(this.fileMonitorOf(config));
        final CountDownLatch reloaded = new CountDownLatch(1);
        final Thread reload = new Thread(() -> {
            config.load();
            reloaded.countDown();
        });
        reload.setDaemon(true);
        try {
            config.removeProperty("jails.cell");
            config.save();

            reload.start();
            assertFalse(reloaded.await(1, TimeUnit.SECONDS),
                    "a reload returned while a write to the same file was still in flight, so it parsed the file that write was going to replace and took the deleted cell back out of it: EssenceConfiguration#load has to settle the queued write, or wait for the one in flight, before it reads the file");
        } finally {
            held.release();
            EssenceConfiguration.flushPendingWrites();
        }
        reload.join(TimeUnit.SECONDS.toMillis(10));

        config.load();
        assertFalse(config.hasProperty("jails.cell"),
                "the write that followed the delete left the cell in the file, so the store serves it again the next time it is loaded");
    }

    @Test
    public void aWriteQueuedBehindAnotherStillReachesTheFile(@TempDir final Path folder) throws Exception {
        final EssenceConfiguration config = this.store(folder);
        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            config.setProperty("jails.first", this.at(1.5, 70.0, 1.5));
            config.save();
            config.setProperty("jails.second", this.at(2.5, 70.0, 2.5));
            config.save();
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }

        config.load();
        assertTrue(config.hasProperty("jails.first"),
                "the cell written before the queued write was lost: of two queued writes only the last one writes the file, and the node it writes has to carry both");
        assertTrue(config.hasProperty("jails.second"), "the cell written last never reached the file");
    }

    private EssenceConfiguration store(final Path folder) throws Exception {
        final File file = new File(folder.toFile(), "jail.yml");
        Files.write(file.toPath(), "# jails\n".getBytes(StandardCharsets.UTF_8));
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();
        return config;
    }

    /**
     * Returns the monitor {@link ConfigurationSaveTask} holds while it writes this configuration's file, so a test can
     * keep a queued write from replacing the file while it drives the reload that races it.
     *
     * @param config the configuration whose file is under test
     * @return the loader other threads of this configuration synchronize on
     */
    private Object fileMonitorOf(final EssenceConfiguration config) throws Exception {
        final Field loader = EssenceConfiguration.class.getDeclaredField("loader");
        loader.setAccessible(true);
        return loader.get(config);
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(world, x, y, z);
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
        assertTrue(held.started.await(10, TimeUnit.SECONDS),
                "the write queue never started the task that holds it, so the ordering under test cannot be set up");
        return held;
    }

    /**
     * Holds a configuration's file monitor on another thread, so a write that has already been taken off the queue
     * cannot finish while the test drives the reload.
     *
     * @param monitor the monitor {@link ConfigurationSaveTask} and {@link EssenceConfiguration#load()} synchronize on
     * @return the holder, which must be released in a finally block
     */
    private static HeldFileMonitor holdTheFileMonitor(final Object monitor) throws InterruptedException {
        final HeldFileMonitor held = new HeldFileMonitor(monitor);
        final Thread thread = new Thread(held);
        thread.setDaemon(true);
        thread.start();
        assertTrue(held.holding.await(10, TimeUnit.SECONDS),
                "the file monitor was never taken, so a write to the file could land while this test drives the reload and the ordering under test cannot be set up");
        return held;
    }

    /**
     * Holds a configuration's file monitor for as long as the test needs it, and gives up after ten seconds so a
     * failing test cannot wedge the writes of the classes that run after it.
     */
    private static final class HeldFileMonitor implements Runnable {
        private final Object monitor;
        private final CountDownLatch holding = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        HeldFileMonitor(final Object monitor) {
            this.monitor = monitor;
        }

        @Override
        public void run() {
            synchronized (this.monitor) {
                this.holding.countDown();
                try {
                    this.release.await(10, TimeUnit.SECONDS);
                } catch (final InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        void release() {
            this.release.countDown();
        }
    }

    /**
     * Holds the write queue for as long as the test needs it, and gives up after ten seconds so a failing test cannot
     * wedge the queue for the classes that run after it.
     */
    private static final class HeldWriteQueue implements Runnable {
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);

        @Override
        public void run() {
            this.started.countDown();
            try {
                this.release.await(10, TimeUnit.SECONDS);
            } catch (final InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        void release() {
            this.release.countDown();
        }
    }
}
