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

import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a random teleport location whose configured world is not loaded refuses the teleport instead of dropping
 * the player in whichever world happens to be first.
 *
 * <p>{@code getCenter} used to substitute the border centre of {@code getWorlds().get(0)} for a centre naming an
 * unloaded world and then write that substitution back through {@code setCenter}, so one unloaded world permanently
 * retargeted the entry: the world the admin configured was gone from {@code tpr.yml} and the next load believed the
 * wrong world was intended. The lookup now answers {@code null} and the file keeps what it had, which is what the
 * two assertions below pin: no location out of the lookup, and the configured world name still on disk.</p>
 *
 * <p>The offset a teleport lands on is pinned here too, because it is the same store and the same
 * {@code tpr.yml}: a location's {@code min-range} has to hold on both axes, and the Z draw used to span
 * {@code [-minRange, maxRange]} so about half of every Z offset landed inside the ring it was configured to avoid.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class RandomTeleportTest {

    /** The location a server owner left behind after deleting its world. */
    private static final String BROKEN_GROUP = "woods";
    private static final String BROKEN_WORLD = "woodsWorld";
    /** A group whose world the mock server does have, so a blanket refusal would fail the suite. */
    private static final String LOADED_GROUP = "plains";
    private static final String LOADED_WORLD = "tprLoadedWorld";
    /** The first loaded world, which is the centre {@code getCenter} used to substitute, and write down. */
    private static final String FALLBACK_WORLD = "tprFallbackWorld";

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld(FALLBACK_WORLD);
        this.server.addSimpleWorld(LOADED_WORLD);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeTprYml() throws IOException {
        // A write queued by another test would otherwise land after this one and be read back as this file.
        EssenceConfiguration.flushPendingWrites();
        Files.write(this.tprFile().toPath(), tprYml().getBytes(StandardCharsets.UTF_8));
        this.ess.getRandomTeleport().reloadConfig();
    }

    @Test
    public void unloadedWorldProducesNoLocation() {
        final RandomTeleport randomTeleport = this.ess.getRandomTeleport();

        assertNull(randomTeleport.getCenter(BROKEN_GROUP),
                "getCenter must not fall back to another world's border centre");

        final CompletableFuture<Location> lookup = randomTeleport.getRandomLocation(BROKEN_GROUP);
        assertTrue(lookup.isCompletedExceptionally(), "a group whose world is not loaded must yield no teleport location");
        final ExecutionException failure = assertThrows(ExecutionException.class, lookup::get);
        assertEquals("tprWorldNotLoaded", ((TranslatableException) failure.getCause()).getTlKey());
    }

    @Test
    public void unloadedWorldIsNotWrittenBackToTheFile() throws IOException {
        this.ess.getRandomTeleport().getCenter(BROKEN_GROUP);

        EssenceConfiguration.flushPendingWrites();
        final String onDisk = this.readTprFile();
        assertTrue(onDisk.contains(BROKEN_WORLD), "tpr.yml must keep the world the group was configured for");
        assertFalse(onDisk.contains(FALLBACK_WORLD), "no fallback centre may be persisted");
        assertEquals(tprYml(), onDisk, "the failing lookup must not rewrite tpr.yml at all");
    }

    @Test
    public void loadedWorldStillResolves() {
        final Location center = this.ess.getRandomTeleport().getCenter(LOADED_GROUP);

        assertNotNull(center, "a group whose world is loaded must still resolve");
        assertEquals(LOADED_WORLD, center.getWorld().getName());
    }

    /**
     * A min-range has to hold on both axes. The offset is drawn as a point in the square ring between the two ranges
     * and then turned a quarter at a time, so both components must land between them in magnitude; the Z draw spanned
     * {@code [-minRange, maxRange]} instead, which let a 500/2000 setup drop a player twelve blocks from the centre,
     * inside the ring the setting exists to keep them out of.
     *
     * <p>The arithmetic is read from {@link RandomTeleport#randomOffset} rather than through a lookup: a real draw
     * needs a world-info provider and a chunk load per sample, so a case that could not afford thousands of draws
     * could not see a bug that shows up in about half of them.</p>
     */
    @Test
    public void everyRandomOffsetStaysAtLeastTheMinimumRangeFromTheCentre() {
        final double minRange = 500.0D;
        final double maxRange = 2000.0D;

        for (int draw = 0; draw < 5000; draw++) {
            final double[] offset = RandomTeleport.randomOffset(minRange, maxRange);

            assertTrue(Math.abs(offset[0]) >= minRange,
                    "draw " + draw + " put the teleport " + offset[0] + " blocks out on X: min-range " + minRange
                            + " has to hold on both axes");
            assertTrue(Math.abs(offset[1]) >= minRange,
                    "draw " + draw + " put the teleport " + offset[1] + " blocks out on Z: min-range " + minRange
                            + " has to hold on both axes");
            assertTrue(Math.abs(offset[0]) <= maxRange && Math.abs(offset[1]) <= maxRange,
                    "draw " + draw + " landed beyond max-range " + maxRange + ": " + offset[0] + ", " + offset[1]);
        }
    }

    private File tprFile() {
        return this.ess.getRandomTeleport().getFile();
    }

    private String readTprFile() throws IOException {
        return new String(Files.readAllBytes(this.tprFile().toPath()), StandardCharsets.UTF_8);
    }

    private static String tprYml() {
        return "locations:\n"
                + "  " + BROKEN_GROUP + ":\n"
                + centerBlock(BROKEN_WORLD, 100.0)
                + "    min-range: 10.0\n"
                + "    max-range: 100.0\n"
                + "  " + LOADED_GROUP + ":\n"
                + centerBlock(LOADED_WORLD, -40.0)
                + "    min-range: 10.0\n"
                + "    max-range: 100.0\n";
    }

    private static String centerBlock(final String worldName, final double coordinate) {
        return "    center:\n"
                + "      world: " + worldName + "\n"
                + "      world-name: " + worldName + "\n"
                + "      x: " + coordinate + "\n"
                + "      y: 64.0\n"
                + "      z: " + coordinate + "\n"
                + "      yaw: 0.0\n"
                + "      pitch: 0.0\n";
    }
}
