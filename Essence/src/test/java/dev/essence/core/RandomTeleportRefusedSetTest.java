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
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins that a {@code /settpr} whose {@code tpr.yml} refused the write does not leave the store serving it.
 *
 * <p>{@code RandomTeleport#setCenter}, {@code setMinRange} and {@code setMaxRange} write the value into the live node,
 * call {@code EssenceConfiguration#save()} - the queued path, whose refusal is only logged - and then re-parse the live
 * node and clear the location cache. So the admin is told the value was set, {@code /tpr} uses it at once, and the file
 * the next start reads may never have taken it.</p>
 *
 * <p>The disk is refused by taking the write permission off the data folder, which makes the temp file the write goes
 * through impossible to create; nothing here stubs the save.</p>
 */
public class RandomTeleportRefusedSetTest {

    private static final String GROUP = "plains";
    private static final String WORLD = "tprRefusedWorld";

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld(WORLD);
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeTprYml() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = ess.getRandomTeleport().getFile();
        final String yml = "locations:\n"
                + "  " + GROUP + ":\n"
                + "    center:\n"
                + "      world: " + WORLD + "\n"
                + "      world-name: " + WORLD + "\n"
                + "      x: 100.0\n"
                + "      y: 64.0\n"
                + "      z: 100.0\n"
                + "      yaw: 0.0\n"
                + "      pitch: 0.0\n"
                + "    min-range: 10.0\n"
                + "    max-range: 100.0\n";
        Files.write(file.toPath(), yml.getBytes(StandardCharsets.UTF_8));
        ess.getRandomTeleport().reloadConfig();
    }

    @Test
    public void aCenterTheFileRefusedIsNotServed() throws Exception {
        final RandomTeleport randomTeleport = ess.getRandomTeleport();
        assertEquals(100.0, randomTeleport.getCenter(GROUP).getX(), 1.0E-9,
                "tpr.yml was not read back, so there is nothing for the refused write below to replace");

        final File dataFolder = ess.getDataFolder();
        dataFolder.setWritable(false);
        try {
            randomTeleport.setCenter(GROUP, this.at(500.0));
            EssenceConfiguration.flushPendingWrites();
        } catch (final IllegalStateException refused) {
            // The fix answers the refusal here; the assertion below is the state it has to leave behind.
        } finally {
            dataFolder.setWritable(true);
        }

        assertEquals(100.0, randomTeleport.getCenter(GROUP).getX(), 1.0E-9,
                "the store is serving the center tpr.yml refused while /settpr answered that it was set:"
                        + " RandomTeleport#setCenter writes the live node and only queues the file write, so a refusal"
                        + " is logged, the store re-parses the node it just changed and /tpr draws from an area the"
                        + " admin was told was configured but the next start reads the old center back");
    }

    @Test
    public void anAcceptedCenterIsServedAndReachesTheFile() throws Exception {
        final RandomTeleport randomTeleport = ess.getRandomTeleport();
        randomTeleport.setCenter(GROUP, this.at(500.0));
        EssenceConfiguration.flushPendingWrites();

        assertEquals(500.0, randomTeleport.getCenter(GROUP).getX(), 1.0E-9,
                "a center its file accepted was not served, so the refusal above proves nothing");
        randomTeleport.reloadConfig();
        assertEquals(500.0, randomTeleport.getCenter(GROUP).getX(), 1.0E-9,
                "the accepted center never reached tpr.yml: a reload read the old one back, so the store served a"
                        + " center the next start would not have");
    }

    private Location at(final double x) {
        return new Location(world, x, 64.0, x, 0.0F, 0.0F);
    }
}
