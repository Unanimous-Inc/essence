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
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the kit item and delay writes the kit settings screen performs, including the refused disk write. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class KitsEditTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("kitworld");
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
        Files.write(this.kitsFile().toPath(), "kits: {}\n".getBytes(StandardCharsets.UTF_8));
        this.ess.getKits().reloadConfig();
    }

    @Test
    public void kitItemsAndDelayCanBeEditedAndTheLastLineIsKept() {
        final Kits kits = this.ess.getKits();
        kits.addKit("probe", Collections.singletonList("stone 1"), 5L);

        assertTrue(kits.setKitDelay("probe", 30L), "setting the kit delay failed");
        assertEquals(30L, kits.kitDelay("probe"), "the store still serves the old delay");
        assertTrue(kits.addKitLine("probe", "dirt 2"), "adding a kit line failed");
        assertEquals(Arrays.asList("stone 1", "dirt 2"), kits.kitItems("probe"),
                "the added line is not in the kit the store serves");
        assertTrue(kits.setKitLine("probe", 0, "stone 8"), "replacing a kit line failed");
        assertEquals("stone 8", kits.kitItems("probe").get(0), "the replaced line is not served");
        assertTrue(kits.removeKitLine("probe", 0), "removing a kit line failed");
        assertEquals(Collections.singletonList("dirt 2"), kits.kitItems("probe"),
                "the removed line is still served");
        assertFalse(kits.removeKitLine("probe", 0), "the last kit line was removed");
        assertEquals(1, kits.kitItems("probe").size(), "the kit lost its last line");
    }

    @Test
    public void aRefusedKitWriteLeavesTheKitAlone() throws IOException {
        final Kits kits = this.ess.getKits();
        kits.addKit("probe", Collections.singletonList("stone 1"), 5L);
        final File file = this.kitsFile();
        assertTrue(file.setWritable(false), "could not make kits.yml read-only for the refusal case");
        try {
            assertThrows(IllegalStateException.class, () -> kits.setKitDelay("probe", 99L),
                    "a refused write did not report the refusal");
            assertEquals(5L, kits.kitDelay("probe"), "a refused write still changed the served delay");
        } finally {
            file.setWritable(true);
        }
    }

    private File kitsFile() {
        return new File(this.ess.getDataFolder(), "kits.yml");
    }
}
