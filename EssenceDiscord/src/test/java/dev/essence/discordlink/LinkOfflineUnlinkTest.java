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
package dev.essence.discordlink;

import dev.essence.core.IEssence;
import dev.essence.discordlink.rolesync.RoleSyncManager;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a link can be removed while its player is offline.
 *
 * <p>The link lives in the store, not on the player object, so an operator unlinking a uuid - the API entry point and
 * the one an admin tool uses - has to work whether or not that player is connected. The removal reads the player only
 * to put a name on the status event, which makes the offline case ordinary rather than exceptional.</p>
 */
public class LinkOfflineUnlinkTest {

    private static final UUID PLAYER = UUID.fromString("b2e5c914-7d38-4a06-9f51-8c3a6e0d4f27");
    private static final String DISCORD_ID = "666666666666666666";

    @TempDir
    File dataFolder;

    private AccountStorage storage;
    private AccountLinkManager accounts;

    @BeforeEach
    public void openStore() throws Exception {
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("offline-unlink-test"));
        final Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);
        when(plugin.getEss()).thenReturn(mock(IEssence.class));
        this.storage = new AccountStorage(plugin);
        this.accounts = new AccountLinkManager(plugin, this.storage, mock(RoleSyncManager.class));
    }

    @AfterEach
    public void closeStore() {
        this.storage.shutdown();
    }

    @Test
    public void aLinkIsRemovedWhileItsPlayerIsOffline() throws Exception {
        this.storage.add(PLAYER, DISCORD_ID);

        assertDoesNotThrow(() -> this.accounts.unlinkAccount(PLAYER),
                "unlinking a uuid whose player is offline threw: the removal reads the player object, so a link can "
                        + "only be taken away while its owner is connected");

        assertNull(this.storage.getDiscordId(PLAYER),
                "the link survived an unlink of an offline player, so the store still maps a Discord account to a "
                        + "player who asked to be unlinked from it");
    }

    @Test
    public void anUnlinkTheDiskRefusesKeepsTheLinkAndReachesTheCaller() throws Exception {
        this.storage.add(PLAYER, DISCORD_ID);
        final File accountFile = new File(this.dataFolder, "accounts.json");
        assertTrue(accountFile.delete(), "the fixture could not clear the file it fills with a directory");
        assertTrue(accountFile.mkdir(), "the fixture could not refuse the disk at " + accountFile);

        assertThrows(RuntimeException.class, () -> this.accounts.unlinkAccount(PLAYER),
                "an unlink whose file could not be written answered the caller with success: the player is told they "
                        + "are unlinked and the link is still on disk");

        assertEquals(DISCORD_ID, this.storage.getDiscordId(PLAYER),
                "the refused unlink dropped the link in memory while the file still held it");
    }
}
