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
package dev.essence.core.holograms;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the colour action's store write: every line moves to the next palette colour and keeps its text. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HologramsRecolourTest {

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("holoworld");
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
    public void emptyTheFile() throws IOException {
        final File file = new File(this.ess.getDataFolder(), Holograms.FILE_NAME);
        Files.write(file.toPath(), "holograms: {}\n".getBytes(StandardCharsets.UTF_8));
        this.ess.getHolograms().reloadConfig();
    }

    @Test
    public void recolourMovesEveryLineToTheNextPaletteColourAndKeepsTheText() {
        final Holograms holograms = this.ess.getHolograms();
        holograms.create("probe", this.world.getSpawnLocation(), "&cOne", "");
        holograms.addLine("probe", "&6Two");

        assertTrue(holograms.recolour("probe"), "the colour action reported no hologram to recolour");
        final List<String> first = holograms.get("probe").getLines();
        assertEquals("&fOne", first.get(0), "the first line did not move to the next palette colour");
        assertEquals("&fTwo", first.get(1), "the second line did not share the new colour");

        assertTrue(holograms.recolour("probe"), "a second colour click was refused");
        assertEquals("&eOne", holograms.get("probe").getLines().get(0),
                "a second click did not advance the palette again");
        assertFalse(holograms.recolour("missing"), "recolouring a hologram that does not exist answered true");
    }
}
