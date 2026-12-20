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
package dev.essence.core.api;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.EssenceUserConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what an NPC account reports when the file behind it refuses the write.
 *
 * <p>The account is announced to another plugin - a Vault shop, a quest plugin, Citizens - and that caller spends
 * against the answer, so an account whose write was refused has to answer that it was not created. The account's own
 * configuration is built inside the method that writes it, so the refusal is scripted by closing that configuration
 * before the call rather than by racing the filesystem: a closed configuration refuses the write on every run.</p>
 */
public class NpcAccountWriteTest {

    private static final String REFUSED = "npcRefusedByTheDisk";
    private static final String ACCEPTED = "npcWrittenByTheDisk";

    private Essence ess;
    private ServerMock server;

    /** Loads the plugin once per case, with the userdata folder every NPC account is written into present. */
    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            assertTrue(userdata.mkdirs(), "the userdata folder every account goes into could not be created: " + userdata);
        }
    }

    /** Settles the work a disconnect or a save hands to the pool, then unloads the plugin. */
    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** An account whose write was refused answers that nothing was created, and is neither cached nor on disk. */
    @Test
    public void anNpcAccountIsNotAnnouncedWhenItsFileRefusesTheWrite() {
        final UUID npcId = accountId(REFUSED);
        final File file = accountFile(npcId);
        final EssenceUserConfiguration config = new EssenceUserConfiguration(REFUSED, npcId, file);
        assertTrue(config.deleteFile(),
            "the fixture could not close the account's configuration, so the write below would land and prove nothing");

        final boolean created = Economy.createNPCFile(REFUSED, config);

        assertFalse(created,
            "the account was announced as created although its file never took the write: the caller spends against "
                + "that answer and the next start has no account to pay, so the money it was given is gone");
        assertNull(this.ess.getUser(npcId),
            "the map answers for an account whose file was never written, so the economy hands out a name with no "
                + "balance behind it");
        assertFalse(file.exists(), "a file appeared for an account whose write was refused: " + file);
    }

    /** The surviving path: the file takes the write, the account answers created, and the map holds it. */
    @Test
    public void anNpcAccountIsAnnouncedOnceItsFileHoldsIt() {
        final UUID npcId = accountId(ACCEPTED);
        final File file = accountFile(npcId);
        final EssenceUserConfiguration config = new EssenceUserConfiguration(ACCEPTED, npcId, file);

        final boolean created = Economy.createNPCFile(ACCEPTED, config);

        assertTrue(created, "the account was refused although its file took the write: " + file);
        assertTrue(file.isFile(), "the file the account is served from was never written: " + file);
        final EssenceUserConfiguration reloaded = new EssenceUserConfiguration(ACCEPTED, npcId, file);
        reloaded.load();
        assertTrue(reloaded.getBoolean("npc", false),
            "the file the account is served from does not hold the npc flag, so the next start reads it as a player");
        assertEquals(this.ess.getSettings().getStartingBalance().doubleValue(), reloaded.getDouble("money", -1.0), 0.0001D,
            "the file does not hold the starting balance the account was created with, so the account is empty when "
                + "the server reads it back");
    }

    /** The name-based UUID the economy derives for an NPC account with this name. */
    private UUID accountId(final String name) {
        return UUID.nameUUIDFromBytes(("NPC:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /** Where the account with this UUID keeps its file. */
    private File accountFile(final UUID npcId) {
        return new File(new File(this.ess.getDataFolder(), "userdata"), npcId + ".yml");
    }
}
