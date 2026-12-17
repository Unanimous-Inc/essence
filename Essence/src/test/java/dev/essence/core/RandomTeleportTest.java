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

import dev.essence.core.commands.Commandtpr;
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
    private User user;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.server.addSimpleWorld(FALLBACK_WORLD);
        this.server.addSimpleWorld(LOADED_WORLD);
        this.user = this.ess.getUser(this.server.addPlayer("tprUser"));
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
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

    @Test
    public void tprRefusesTheGroupInsteadOfTeleportingElsewhere() throws IOException {
        final Commandtpr command = new Commandtpr();
        command.setEssence(this.ess);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> command.run(this.server, this.user, "tpr", new String[] {BROKEN_GROUP}));
        assertEquals("tprWorldNotLoaded", thrown.getTlKey());

        EssenceConfiguration.flushPendingWrites();
        assertTrue(this.readTprFile().contains(BROKEN_WORLD), "the refused command must leave tpr.yml alone");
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
