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
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the lifetime of the per-file entries the write registry keeps, and that the wait a load does on one of them
 * survives the entry being dropped.
 *
 * <p>The registry counts queued writes per canonical path so a load waits for writes another instance queued, which is
 * what a user record rebuilt after a cache eviction needs. The count is the entry's only reason to exist, so an entry
 * outliving its writes is a leak with one element per configuration file the server has ever touched, and every
 * {@code userdata/<uuid>.yml} is one of those. These tests hold the write queue to prove the entry is there while a
 * write is queued, and that it is gone once that write has run.</p>
 */
public class WriteRegistryTest {

    private static ServerMock server;
    private static World world;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("registryWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @Test
    public void aFileWhoseQueuedWritesHaveAllRunKeepsNoEntryInTheRegistry(@TempDir final Path folder) throws Exception {
        final EssenceConfiguration config = this.store(folder);
        final String key = this.keyOf(folder);
        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            for (int burst = 0; burst < 5; burst++) {
                config.setProperty("jails.cell" + burst, this.at(burst, 70.0, burst));
                config.save();
            }
            assertTrue(registry().containsKey(key),
                    "the registry holds no entry for the file this test just queued writes for, so an absent entry after those writes run would prove nothing about the registry dropping it");
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }

        // Read the file itself rather than loading the configuration: a load drops an entry that counts nothing, so
        // loading here would clean up the leak this test is looking for.
        assertTrue(new String(Files.readAllBytes(this.fileIn(folder).toPath()), StandardCharsets.UTF_8).contains("cell4"),
                "the last write of the burst never reached the file, so this test never saw a set of queued writes finish");
        assertFalse(registry().containsKey(key),
                "the registry kept an entry for a file whose writes have all run: on a long-lived server the map then holds one entry per configuration file ever touched, which is every userdata file of every player that has ever been loaded, and nothing but shutdown ever takes them out");
    }

    @Test
    public void aLoadForAFileWithNoQueuedWriteLeavesNoEntryBehind(@TempDir final Path folder) throws Exception {
        final File file = new File(folder.toFile(), "loaded.yml");
        Files.write(file.toPath(), "cells: 4\n".getBytes(StandardCharsets.UTF_8));
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();

        assertTrue(config.hasProperty("cells"),
                "the load parsed nothing, so it never created the entry this test is about");
        assertFalse(registry().containsKey(file.getCanonicalPath()),
                "a load created an entry for a file with no queued write and nothing removed it: nothing counts against that entry, so it can only stay in the map for the life of the process");
    }

    @Test
    public void aRebuiltInstanceStillWaitsForTheEntryTheFirstOneCountedItsWriteOn(@TempDir final Path folder) throws Exception {
        final EssenceConfiguration first = this.store(folder);
        final EssenceConfiguration rebuilt = new EssenceConfiguration(first.getFile());
        final HeldWriteQueue queue = holdTheWriteQueue();
        final CountDownLatch loaded = new CountDownLatch(1);
        final Thread load;
        try {
            first.setProperty("jails.cell", this.at(1.5, 70.0, 1.5));
            first.save();
            load = new Thread(() -> {
                rebuilt.load();
                loaded.countDown();
            });
            load.setDaemon(true);
            load.start();
            assertFalse(loaded.await(1, TimeUnit.SECONDS),
                    "the second configuration parsed the file while the first one's queued write was still waiting: an entry is dropped when its last write ends, so a load that reads the count of an entry the map has already replaced parses past the write that replaced it");
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }
        load.join(TimeUnit.SECONDS.toMillis(10));

        assertFalse(load.isAlive(),
                "the load never returned after the queued write ran, so it waited on a count nothing was going to release");
        assertTrue(rebuilt.hasProperty("jails.cell"),
                "the rebuilt instance parsed the file before the write it was waiting for replaced it, so the cell the write carries never reached the instance the server serves");
    }

    private EssenceConfiguration store(final Path folder) throws Exception {
        final File file = new File(folder.toFile(), "jail.yml");
        Files.write(file.toPath(), "# jails\n".getBytes(StandardCharsets.UTF_8));
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();
        return config;
    }

    /**
     * Returns the registry key a file in this test's folder is counted under, so an assertion can name the entry that
     * belongs to this test alone.
     *
     * @param folder the test's temporary folder
     * @return the canonical path of the file this test's configurations write
     */
    private String keyOf(final Path folder) throws Exception {
        return this.fileIn(folder).getCanonicalPath();
    }

    private File fileIn(final Path folder) {
        return new File(folder.toFile(), "jail.yml");
    }

    /**
     * Returns the write registry, which is private to {@link EssenceConfiguration} and keyed by canonical path.
     *
     * @return the map of queued writes per canonical path
     */
    private static ConcurrentMap<String, ?> registry() throws ReflectiveOperationException {
        final Field writes = EssenceConfiguration.class.getDeclaredField("FILE_WRITES");
        writes.setAccessible(true);
        return (ConcurrentMap<String, ?>) writes.get(null);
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
     * Holds the write queue for as long as the test needs it, and gives up after ten seconds so a failing test cannot
     * wedge the writes of the classes that run after it.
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
