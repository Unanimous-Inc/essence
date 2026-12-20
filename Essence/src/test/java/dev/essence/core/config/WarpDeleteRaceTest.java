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
import dev.essence.core.Warps;
import org.bukkit.Location;
import org.bukkit.World;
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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the ordering between {@code Warps#setWarp} and a delete that runs right after it: {@code /setwarp} writes the
 * warp's file on the calling thread before the store serves the warp, so a delete that follows the set has a file to
 * delete and the warp does not come back on the next reload.
 *
 * <p>The tests hold the write queue itself with a task that waits on a latch. A set that handed its file to that queue
 * would leave the file absent while the store already served the warp, which is what the first case asserts against:
 * a fixture that waited for the file to appear, or slept, would race the executor thread and pass or fail by luck.</p>
 */
public class WarpDeleteRaceTest {

    private static ServerMock server;
    private static World world;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("warpWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @Test
    public void deleteAfterSetWarpDeletesTheWarpTheSetAlreadyWrote(@TempDir final Path folder) throws Exception {
        final Warps warps = new Warps(folder.toFile());
        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            warps.setWarp("market", this.at(10.5, 64.0, -30.5));
            assertTrue(this.warpFile(folder, "market").isFile(),
                    "/setwarp handed the warp's file to the write queue this test holds: Warps#setWarp has to write it on the calling thread, or the store serves a warp that a delete right after the set finds nothing to delete for and a reload drops");

            assertDoesNotThrow(() -> warps.removeWarp("market"),
                    "/delwarp reported warpDeleteError for a warp the set had already written: removing a warp that exists on disk is not a refused delete");
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }

        assertFalse(this.warpFile(folder, "market").isFile(),
                "a write made before /delwarp recreated the warp file after the delete: the warp is gone from the store but comes back on the next reload");
        assertFalse(warps.isWarp("market"), "/delwarp left the warp in the store");
        warps.reloadConfig();
        assertFalse(warps.isWarp("market"), "a reload read the deleted warp back out of the file the queued write recreated");
    }

    @Test
    public void aWriteQueuedBeforeTheDeleteDoesNotResurrectTheWarp(@TempDir final Path folder) throws Exception {
        final Warps warps = new Warps(folder.toFile());
        warps.setWarp("market", this.at(10.5, 64.0, -30.5));
        EssenceConfiguration.flushPendingWrites();
        assertTrue(this.warpFile(folder, "market").isFile(),
                "the first /setwarp never reached the disk, so this test has no warp file for the delete to remove and cannot show one coming back");

        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            warps.setWarp("market", this.at(-4.5, 62.0, 12.5));
            warps.removeWarp("market");
            assertFalse(this.warpFile(folder, "market").isFile(),
                    "/delwarp left the warp file in place, so the delete did not happen at all and this test says nothing about the queued write");
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }

        assertFalse(this.warpFile(folder, "market").isFile(),
                "a write that /setwarp scheduled before /delwarp recreated the warp file after the delete, so the deleted warp comes back on the next reload");
        warps.reloadConfig();
        assertFalse(warps.isWarp("market"), "a reload brought the deleted warp back out of the file the queued write recreated");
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

    private File warpFile(final Path folder, final String name) {
        return new File(new File(folder.toFile(), "warps"), name + ".yml");
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(world, x, y, z);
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
