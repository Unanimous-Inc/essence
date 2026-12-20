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
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what a snapshot taken for a write does while a reload merges its candidate into the same live node.
 *
 * <p>{@code marshalled()} copies {@code configurationNode} holding {@code marshalLock} and nothing else, and
 * {@code merge(candidate)} writes into that same node holding only the file monitor. A save taken off the primary
 * thread - a quit's {@code dispose}, a homes delete on the async pool - therefore iterates a node's children while a
 * reload adds and removes children in it, which is how {@code main} went red at {@code c364a899} with a
 * {@code ConcurrentModificationException} inside {@code HashMap$HashIterator} and no Essence frame above it.</p>
 *
 * <p>The snapshot is forced onto the calling thread: a plugin owner left over from another class would hop the
 * snapshot onto a scheduler this test never ticks, and the race would then be between nothing and nothing.</p>
 */
public class ConfigSnapshotMergeRaceTest {

    /**
     * How many children a merge adds or removes at once, so the copy above has a window to lose.
     *
     * <p>4000 children made this case the largest allocator in the suite: every {@code save()} copies the whole live
     * node and the queued write holds that copy until the next flush, so a run held hundreds of full trees at once and
     * the build's heap ran out inside {@code copyInto} on a sibling pull request that touches none of these files.
     * The race needs the merge to restructure a map while a copy walks it, not a big map, so the window is widened
     * with saves rather than children.</p>
     */
    private static final int CELLS = 400;
    /** How many merges run while the snapshot threads work. */
    private static final int MERGES_PER_RUN = 120;
    /** How many snapshots one thread takes. Smaller trees copy faster, so the count carries the window instead. */
    private static final int SAVES_PER_RUN = 800;
    /** How many threads take snapshots at once, so a run that is about to get lucky still loses the race. */
    private static final int SNAPSHOTTERS = 2;
    /** How many times the race is run. JoJo's rule: a race case that fails one run in five proves nothing. */
    private static final int RACE_RUNS = 20;

    private static ServerMock server;
    private static World world;
    private static Object previousOwner;

    @BeforeAll
    public static void mockServer() throws Exception {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("snapshotWorld");
        final Field owner = EssenceConfiguration.class.getDeclaredField("primaryThreadOwner");
        owner.setAccessible(true);
        previousOwner = owner.get(null);
        EssenceConfiguration.setPrimaryThreadOwner(null);
    }

    @AfterAll
    public static void unmockServer() throws Exception {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        final Field owner = EssenceConfiguration.class.getDeclaredField("primaryThreadOwner");
        owner.setAccessible(true);
        owner.set(null, previousOwner);
    }

    @Test
    public void aSnapshotTakenDuringAMergeNeverSeesTheNodeChangeUnderIt(@TempDir final Path folder) throws Exception {
        final long started = System.nanoTime();
        final EssenceConfiguration config = this.store(folder, "jail.yml");
        final EssenceConfiguration candidates = this.store(folder, "candidate.yml");

        int races = 0;
        int concurrentModifications = 0;
        final List<Throwable> other = new ArrayList<>();
        for (int run = 0; run < RACE_RUNS; run++) {
            final int cells = run % 2 == 0 ? CELLS : 8;
            for (int cell = 0; cell < cells; cell++) {
                candidates.setProperty("jails.cell" + cell, this.at(1.5, 70.0, cell));
            }
            for (int cell = cells; cell < CELLS; cell++) {
                candidates.removeProperty("jails.cell" + cell);
            }
            candidates.writeNow();
            final CommentedConfigurationNode candidate = candidates.readCandidateOrEmpty();

            final AtomicBoolean stop = new AtomicBoolean();
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final List<Thread> snapshotters = new ArrayList<>();
            for (int thread = 0; thread < SNAPSHOTTERS; thread++) {
                final Thread snapshotter = new Thread(() -> {
                    for (int save = 0; save < SAVES_PER_RUN && !stop.get(); save++) {
                        try {
                            config.save();
                        } catch (final Throwable thrown) {
                            failure.compareAndSet(null, thrown);
                            return;
                        }
                    }
                });
                snapshotter.setDaemon(true);
                snapshotter.start();
                snapshotters.add(snapshotter);
            }
            for (int merge = 0; merge < MERGES_PER_RUN; merge++) {
                config.merge(candidate);
                // Drain after every merge: a queued save holds a full copy of the tree until it runs, and the old
                // every-tenth-merge drain is what let a run keep hundreds of copies alive at once.
                EssenceConfiguration.flushPendingWrites();
            }
            stop.set(true);
            for (final Thread snapshotter : snapshotters) {
                snapshotter.join(TimeUnit.SECONDS.toMillis(10));
            }
            EssenceConfiguration.flushPendingWrites();
            races++;

            final Throwable thrown = failure.get();
            if (thrown == null) {
                continue;
            }
            if (thrown instanceof ConcurrentModificationException) {
                concurrentModifications++;
            } else {
                other.add(thrown);
            }
        }

        System.out.println("ConfigSnapshotMergeRaceTest: " + CELLS + " cells, " + races + " runs of " + MERGES_PER_RUN
                + " merges and " + SAVES_PER_RUN + " saves per thread on " + SNAPSHOTTERS + " threads, "
                + concurrentModifications + " concurrent modifications, " + other.size() + " other failures, "
                + (System.nanoTime() - started) / 1000000L + " ms, max heap "
                + Runtime.getRuntime().maxMemory() / (1024L * 1024L) + " MiB");

        final String otherFailure = other.isEmpty() ? "none" : String.valueOf(other.get(0));
        assertTrue(other.isEmpty(),
                "a snapshot taken for a write threw something other than the concurrent modification this case is "
                        + "about: " + otherFailure);
        assertEquals(0, concurrentModifications,
                "a write's snapshot iterated the live node while a reload merged into it: " + concurrentModifications
                        + " of " + races + " races threw ConcurrentModificationException out of "
                        + "configurationNode.copy(), which loses the write and, on the server, blames whichever class "
                        + "loaded next. EssenceConfiguration#merge and #swap have to hold the marshal lock the snapshot "
                        + "copy takes");

        for (int cell = 0; cell < CELLS; cell++) {
            candidates.removeProperty("jails.cell" + cell);
        }
        candidates.setProperty("jails.final", this.at(2.5, 71.0, 2.5));
        candidates.writeNow();
        config.merge(candidates.readCandidateOrEmpty());
        assertTrue(config.hasProperty("jails.final"),
                "the store serves the tree the merge built: a lock that reordered the merge against the snapshot could "
                        + "stop the exception and still leave the node on the previous candidate");
        assertFalse(config.hasProperty("jails.cell0"),
                "the merge removed every cell and the node the store serves still has them: " + config.hasProperty("jails.cell0"));
    }

    private EssenceConfiguration store(final Path folder, final String name) throws Exception {
        final File file = new File(folder.toFile(), name);
        Files.write(file.toPath(), "# store\n".getBytes(StandardCharsets.UTF_8));
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();
        return config;
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(world, x, y, z);
    }
}
