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

import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a cell whose write {@code jail.yml} refused is not left in the node the next write marshals.
 *
 * <p>{@code Jails#setJail} writes the cell into the live configuration and only then asks the file to take it, and a
 * refusal throws without putting the node back. {@code /setjail} answers {@code jailSetFailed} and the store stops
 * serving the cell - so the admin is told it was not created - but the cell is still in the node. The next jail that
 * is written marshals the whole root, so the refused cell lands in {@code jail.yml} anyway and the next start lists a
 * jail the admin was told had not been created.</p>
 *
 * <p>The disk is refused by taking the write permission off the data folder, which makes the temp file the write goes
 * through impossible to create; nothing here stubs the save.</p>
 */
public class JailRefusedSetTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("jailRefusedWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        // TESTING stays set across the unmock: Essence#onDisable asks a provider for the server state unless TESTING
        // short-circuits it, and the provider is gone by then.
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aCellTheFileRefusedIsNotWrittenByTheNextOneThatSucceeds() throws Exception {
        final Jails jails = (Jails) ess.getJails();
        jails.setJail("market", this.at(10.5));

        final File dataFolder = ess.getDataFolder();
        final File file = new File(dataFolder, "jail.yml");
        assertTrue(file.isFile(), "jail.yml was never written, so there is no file for the refused write below");
        assertTrue(dataFolder.setWritable(false),
                "the data folder could not be made read-only, so no write is refused and this test proves nothing");
        try {
            assertThrows(Exception.class, () -> jails.setJail("ghost", this.at(20.5)),
                    "the store accepted a cell its file could not be written for");
        } finally {
            dataFolder.setWritable(true);
        }

        jails.setJail("spawn", this.at(-30.5));

        final String written = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertFalse(written.contains("ghost"),
                "the cell whose write jail.yml refused is in the file after the next jail was written: /setjail told"
                        + " the admin 'ghost' was not created and the store does not serve it, but Jails#setJail leaves"
                        + " it in the live node and the next successful write marshals the whole root, so the next"
                        + " start lists a cell the admin was told did not exist. jail.yml held: " + written);
        assertTrue(written.contains("spawn"),
                "the jail whose write succeeded was not written, so the file above proves nothing: " + written);
        assertTrue(jails.getList().contains("spawn"),
                "the store does not serve the jail whose write succeeded: " + jails.getList());
    }

    private Location at(final double x) {
        return new Location(world, x, 64.0, 0.5, 0.0F, 0.0F);
    }
}
