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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a reload does to a warp whose write is still queued: {@code warps/<name>.yml} is one file per warp and
 * {@code Warps#reloadConfig} parses every file in the folder again, so a reload that runs before the queued write
 * replaces the file reads the previous contents back.
 *
 * <p>{@link EssenceConfiguration#load()} settles a write queued on the same instance (essence#114), but the pending
 * write counter belongs to the instance that scheduled the write while the warp folder is owned by the file, so a
 * reload that builds a fresh instance per file starts from a counter that reads zero and parses a file the write has
 * not reached. On a server that is {@code /setwarp} followed by {@code /essence reload}, which serves the old
 * location, or the warp missing entirely when the file has not been created yet.</p>
 *
 * <p>The write is kept from running by holding the write queue with a task that waits on a latch, so the write is
 * provably still queued when the reload runs; waiting for the file to appear, or sleeping, would race the executor
 * thread and pass or fail by luck.</p>
 */
public class WarpReloadRaceTest {

    private static ServerMock server;
    private static World world;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("warpReloadWorld");
    }

    @AfterAll
    public static void unmockServer() {
        MockBukkit.unmock();
    }

    @Test
    public void aReloadKeepsTheNewLocationOfAWarpWhoseWriteIsStillQueued(@TempDir final Path folder) throws Exception {
        final File warpsFolder = folder.toFile();
        final Warps warps = new Warps(warpsFolder);
        warps.setWarp("market", this.at(10.5, 64.0, -30.5));
        EssenceConfiguration.flushPendingWrites();
        assertTrue(this.warpFile(warpsFolder, "market").isFile(),
                "the warp file was never written, so the reload below has nothing to read back and this test proves nothing");

        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            warps.setWarp("market", this.at(20.5, 64.0, -40.5));
            warps.reloadConfig();

            assertEquals(20.5, warps.getWarp("market").getX(), 1.0E-9,
                    "a reload read the warp file the queued /setwarp write had not replaced, so it serves the previous location until the next reload: Warps#reloadConfig parses the file through a configuration instance that cannot see the write still queued for it");
        } finally {
            queue.release();
            // In the finally, not after the assertions: the released write has to land before JUnit deletes the temp
            // directory, or it races the delete and fails the test with an IOException from the teardown rather than
            // from anything this test pins. A failing assertion skips everything after the finally, so it has to be here.
            EssenceConfiguration.flushPendingWrites();
        }
    }

    @Test
    public void aReloadKeepsANewWarpWhoseFileIsStillQueued(@TempDir final Path folder) throws Exception {
        final File warpsFolder = folder.toFile();
        final Warps warps = new Warps(warpsFolder);
        final HeldWriteQueue queue = holdTheWriteQueue();
        try {
            warps.setWarp("fresh", this.at(1.5, 70.0, 1.5));
            assertFalse(this.warpFile(warpsFolder, "fresh").isFile(),
                    "the warp file had already been written, so the reload below is not racing a queued write: the write queue was held by a task waiting on a latch");

            warps.reloadConfig();

            assertTrue(warps.isWarp("fresh"),
                    "a reload dropped a warp whose file was still queued for writing, so /warp fresh fails until the file appears and the server is reloaded again");
        } finally {
            queue.release();
            EssenceConfiguration.flushPendingWrites();
        }
        assertTrue(this.warpFile(warpsFolder, "fresh").isFile(), "the queued write never reached the file");
    }

    private File warpFile(final File warpsFolder, final String name) {
        return new File(new File(warpsFolder, "warps"), name + ".yml");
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
