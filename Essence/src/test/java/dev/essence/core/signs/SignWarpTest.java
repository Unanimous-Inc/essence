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
package dev.essence.core.signs;

import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.Warps;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.legacy.api.IEssence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins when a {@code [Warp]} sign is created: on whether the store holds a warp of that name, never on whether the
 * world that warp points at is loaded right now.
 *
 * <p>A warp file records the world by name, and the store resolves that name into a {@code Location} only when the
 * world is loaded. So {@code Warps#getWarp} throws {@code WarpNotFoundException} for a warp that plainly exists -
 * "market" in a world this server has not loaded - and a creation check that asked it answered "that warp does not
 * exist" to a player who was reading its name off the warp list. Existence is {@code Warps#isWarp}'s answer, which is
 * what the interact path already uses.</p>
 *
 * <p>The store is the real one over a temporary folder, so the unloaded-world state is the one a server really
 * produces; only the sign and the plugin are doubles. No plugin is loaded, which keeps this class out of the suite's
 * plugin-load budget.</p>
 */
public class SignWarpTest {

    private static final String LOADED = "market";

    private static final String UNLOADED = "stall";

    private static final String LOADED_WORLD = "warpWorld";

    private static final String UNLOADED_WORLD = "notLoadedHere";

    private static ServerMock server;

    @BeforeAll
    public static void mockServer() {
        server = MockBukkit.mock();
        server.addSimpleWorld(LOADED_WORLD);
    }

    @AfterAll
    public static void unmockServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @Test
    public void aSignForAWarpInAWorldThatIsNotLoadedIsCreated(@TempDir final Path folder) throws Exception {
        final Warps warps = this.warps(folder);
        assertEquals(LOADED_WORLD, warps.getWarp(LOADED).getWorld().getName(),
                "the fixture warp in the loaded world does not resolve, so the store is not being read as this case "
                        + "assumes");
        assertTrue(warps.isWarp(UNLOADED), "the fixture warp in the unloaded world is not in the store");
        assertThrows(WarpNotFoundException.class, () -> warps.getWarp(UNLOADED),
                "the fixture warp resolves although its world is not loaded, so this case proves nothing about the "
                        + "unloaded-world state");

        assertTrue(new SignWarp().onSignCreate(this.sign(UNLOADED), mock(User.class), "tester", this.essence(warps)),
                "creating a sign for a warp whose world is not loaded was refused: the warp exists, and which world it "
                        + "points at is the store's business, not the sign's");
    }

    @Test
    public void aSignForAWarpThatDoesNotExistIsStillRefused(@TempDir final Path folder) throws Exception {
        final Warps warps = this.warps(folder);

        final SignException refused = assertThrows(SignException.class,
                () -> new SignWarp().onSignCreate(this.sign("nowhere"), mock(User.class), "tester", this.essence(warps)),
                "a sign was created for a warp no file holds");
        assertEquals("warpNotExist", refused.getTlKey(),
                "a warp that really is missing has to keep the store's own 'does not exist' answer");
    }

    private Warps warps(final Path folder) throws IOException {
        final File warpsFolder = new File(folder.toFile(), "warps");
        assertTrue(warpsFolder.mkdirs(), "the fixture needs a warps folder under " + folder);
        this.warpFile(warpsFolder, LOADED, LOADED_WORLD);
        this.warpFile(warpsFolder, UNLOADED, UNLOADED_WORLD);
        return new Warps(folder.toFile());
    }

    private void warpFile(final File warpsFolder, final String name, final String world) throws IOException {
        final String warp = "name: " + name + System.lineSeparator()
                + "world: " + world + System.lineSeparator()
                + "x: 10.5" + System.lineSeparator()
                + "y: 64.0" + System.lineSeparator()
                + "z: -30.5" + System.lineSeparator()
                + "yaw: 0.0" + System.lineSeparator()
                + "pitch: 0.0" + System.lineSeparator();
        Files.write(new File(warpsFolder, name + ".yml").toPath(), warp.getBytes(StandardCharsets.UTF_8));
    }

    /** A sign whose second line names the warp and whose charge line is empty. */
    private EssenceSign.ISign sign(final String warpName) {
        final EssenceSign.ISign sign = mock(EssenceSign.ISign.class);
        when(sign.getLine(0)).thenReturn("");
        when(sign.getLine(1)).thenReturn(warpName);
        when(sign.getLine(2)).thenReturn("");
        when(sign.getLine(3)).thenReturn("");
        return sign;
    }

    private IEssence essence(final Warps warps) {
        final IEssence essence = mock(IEssence.class);
        when(essence.getWarps()).thenReturn(warps);
        return essence;
    }
}
