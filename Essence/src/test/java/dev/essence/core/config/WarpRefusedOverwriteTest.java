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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a warp whose file refused an overwrite stays where the file has it.
 *
 * <p>{@code /setwarp} answers the failure - {@code Commandsetwarp#store} turns the store's {@code IllegalStateException}
 * into an error and sends {@code warpSet} only after it returns - but the store had already written the new location
 * into the live configuration it serves {@code /warp} from. So the operator was told the set failed, the file kept the
 * old location for the next start, and every {@code /warp} in between moved players to the place the operator believes
 * was not saved.</p>
 *
 * <p>The disk is refused by taking the write permission off the warps folder, which makes the temp file the write goes
 * through impossible to create; nothing here stubs the save.</p>
 */
public class WarpRefusedOverwriteTest {

    private static ServerMock server;
    private static World world;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("warpRefusedWorld");
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @Test
    public void aRefusedOverwriteLeavesTheWarpWhereTheFileHasIt(@TempDir final Path folder) throws Exception {
        final Warps warps = new Warps(folder.toFile());
        warps.setWarp("market", this.at(10.5, 64.0, -30.5));
        assertEquals(10.5, warps.getWarp("market").getX(), 1.0E-9, "the warp was never stored, so nothing is overwritten");

        final File warpsFolder = new File(folder.toFile(), "warps");
        assertTrue(warpsFolder.setWritable(false), "the warps folder could not be made read-only, so no write is refused");
        try {
            assertThrows(IllegalStateException.class, () -> warps.setWarp("market", this.at(20.5, 64.0, -40.5)),
                    "the store accepted an overwrite its file could not be written for");
        } finally {
            warpsFolder.setWritable(true);
        }

        assertEquals(10.5, warps.getWarp("market").getX(), 1.0E-9,
                "the store kept serving the location the file refused while /setwarp answered that the warp could not"
                        + " be written: the operator is told the set failed and every /warp until the next start still"
                        + " moves players to it, because Warps#setWarp writes the new location into the live"
                        + " configuration before the file refuses it and never puts the old one back");
    }

    @Test
    public void anAcceptedOverwriteMovesTheWarpAndServesTheNewLocation(@TempDir final Path folder) throws Exception {
        final Warps warps = new Warps(folder.toFile());
        warps.setWarp("market", this.at(10.5, 64.0, -30.5));
        warps.setWarp("market", this.at(20.5, 64.0, -40.5));

        assertEquals(20.5, warps.getWarp("market").getX(), 1.0E-9,
                "an overwrite its file accepted did not move the warp the store serves, so the restore a refused"
                        + " overwrite performs is running on the path that succeeded");
        assertEquals(20.5, new Warps(folder.toFile()).getWarp("market").getX(), 1.0E-9,
                "the overwrite was served but never reached the file, so the next start reads the old location back");
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(world, x, y, z, 0.0F, 0.0F);
    }
}
