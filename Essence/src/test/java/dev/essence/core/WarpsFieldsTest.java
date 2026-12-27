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

import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the warp category and permission writes the warp settings screen performs, including a refused write. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WarpsFieldsTest {

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("warpworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void emptyTheFolder() throws IOException {
        final File warps = new File(this.ess.getDataFolder(), "warps");
        final File[] files = warps.listFiles();
        if (files != null) {
            for (final File file : files) {
                if (file.getName().endsWith(".yml")) {
                    Files.delete(file.toPath());
                }
            }
        }
        this.ess.getWarps().reloadConfig();
    }

    @Test
    public void categoryAndPermissionPersistAndClear() throws Exception {
        final Warps warps = this.ess.getWarps();
        warps.setWarp("probe", this.world.getSpawnLocation());

        assertTrue(warps.setWarpCategory("probe", "hub"), "setting the warp category failed");
        assertTrue(warps.setWarpPermission("probe", "essence.custom.probe"), "setting the warp permission failed");
        warps.reloadConfig();

        assertEquals("hub", warps.getWarpCategory("probe"), "the category did not survive a reload");
        assertEquals("essence.custom.probe", warps.getWarpPermission("probe"),
                "the permission did not survive a reload");
        assertTrue(warps.setWarpCategory("probe", ""), "clearing the category failed");
        assertEquals("", warps.getWarpCategory("probe"), "the cleared category still reads a value");
    }

    @Test
    public void aRefusedWarpWriteLeavesTheFieldAlone() throws Exception {
        final Warps warps = this.ess.getWarps();
        warps.setWarp("probe", this.world.getSpawnLocation());
        final File file = new File(new File(this.ess.getDataFolder(), "warps"), "probe.yml");
        assertTrue(file.setWritable(false), "could not make the warp file read-only for the refusal case");
        try {
            assertThrows(IllegalStateException.class, () -> warps.setWarpCategory("probe", "hub"),
                    "a refused write did not report the refusal");
            assertEquals("", warps.getWarpCategory("probe"), "a refused write still changed the category");
        } finally {
            file.setWritable(true);
        }
    }
}
