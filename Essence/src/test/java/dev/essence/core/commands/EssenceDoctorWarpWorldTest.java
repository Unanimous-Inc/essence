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
package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence doctor} names a warp whose world is not loaded, and says nothing otherwise.
 *
 * <p>A warp file keeps the world it was made in, and the store loads it whether or not that world is up: the warp is
 * listed by {@code /warp}, and the moment a player asks for it the location cannot be resolved and the command refuses
 * with "That warp does not exist". The operator's copy of the file says the warp is fine, the player's command says it
 * does not exist, and nothing in the plugin reconciles the two.</p>
 */
public class EssenceDoctorWarpWorldTest {

    private static final String WARP = "nether";
    private static final String MISSING_WORLD = "pvp_nether";

    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void clearWarps() {
        final File[] files = warpsFolder().listFiles();
        if (files != null) {
            for (final File file : files) {
                assertTrue(file.delete(), "the fixture could not clear " + file);
            }
        }
        ess.getWarps().reloadConfig();
    }

    /** The broken warp is reported by name, and the world it names is reported too. */
    @Test
    public void aWarpPointingAtAnUnloadedWorldIsReportedByName() throws Exception {
        writeWarpInWorld(MISSING_WORLD);

        // The premise, stated before anything is read from the command: the warp is listed, and it resolves to
        // nothing. Without both, the case would be reading the doctor's silence about a healthy warp.
        assertTrue(ess.getWarps().getList().contains(WARP),
                "the fixture left no warp called " + WARP + " for the doctor to look at: " + ess.getWarps().getList());
        assertThrows(WarpNotFoundException.class, () -> ess.getWarps().getWarp(WARP),
                "the warp in world " + MISSING_WORLD + " resolved to a location, so it is not the broken one");

        final String said = this.doctor();
        assertTrue(said.contains(WARP) && said.contains(MISSING_WORLD),
                "the doctor did not name the warp and the world it points at: " + said);
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("not loaded"),
                "the doctor named the warp but not the fact that makes it refuse — its world is not loaded: " + said);
        assertTrue(said.contains("Problems found: 1 (of 2 checks)"),
                "the count does not name what it counted, or counted the wrong run — one broken warp out of two checks "
                        + "should read 'Problems found: 1 (of 2 checks)': " + said);
    }

    /** A warps file whose worlds are all up produces the clean line, not a finding. */
    @Test
    public void aHealthyWarpProducesTheCleanLineAndNoFinding() throws Exception {
        writeWarpInWorld("world");
        assertTrue(ess.getWarps().getList().contains(WARP), "the fixture left no warp for the doctor to look at");
        ess.getWarps().getWarp(WARP);

        final String said = this.doctor();
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("no configuration problems"),
                "a healthy warps file produced no clean line, so silence is the only signal a clean config gives: "
                        + said);
        assertTrue(said.contains("(2 checks)"),
                "the clean line does not say how many checks ran, so its assurance outgrows the command as checks are "
                        + "added: the command runs two checks now: " + said);
        assertFalse(said.contains(MISSING_WORLD),
                "the doctor reported " + MISSING_WORLD + " on a warps file that never named it: " + said);
    }

    /** Runs {@code /essence doctor} as the console and answers everything it said. */
    private String doctor() {
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();
        while (console.nextMessage() != null) {
            // Drop whatever the fixture queued, so the text read below is this command's.
        }
        Essence.TESTING = false;
        try {
            assertTrue(server.dispatchCommand(console, "essence doctor"),
                    "the server does not know /essence doctor");
        } finally {
            Essence.TESTING = true;
        }
        final StringBuilder read = new StringBuilder();
        String next = console.nextMessage();
        while (next != null) {
            read.append(next).append('\n');
            next = console.nextMessage();
        }
        return ChatColor.stripColor(read.toString());
    }

    /** Writes a warp at a fixed spot in {@code worldName}, a world this test never loads. */
    private void writeWarpInWorld(final String worldName) throws Exception {
        final Location loc = new Location(server.getWorld("world"), 10.5, 64.0, 10.5);
        ess.getWarps().setWarp(WARP, loc);
        EssenceConfiguration.flushPendingWrites();

        // Rewrite the world the plugin itself serialised: the key names and the file's shape are the plugin's, and
        // only the one value changes, so nothing here guesses at the format.
        final File file = new File(warpsFolder(), WARP + ".yml");
        assertTrue(file.isFile(), "the fixture's own /setwarp left no warp file to rewrite: " + file);
        final String written = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        // Every key whose name holds "world" is rewritten, not only the one this fixture expects: the store resolves
        // the recorded world id first and then the recorded world name, so a fallback left holding the world this test
        // does load would resolve the warp and the premise below would be reading a healthy warp.
        final String patched = written.replaceAll("(?mi)^(\\s*\\S*world\\S*\\s*:\\s*).*$", "$1" + worldName);
        assertTrue(patched.contains("world: " + worldName),
                "the warp file holds no 'world:' line to rewrite, so the fixture cannot place it in " + worldName
                        + ": " + written);
        Files.write(file.toPath(), patched.getBytes(StandardCharsets.UTF_8));
        ess.getWarps().reloadConfig();
    }

    private static File warpsFolder() {
        return new File(ess.getDataFolder(), "warps");
    }
}
