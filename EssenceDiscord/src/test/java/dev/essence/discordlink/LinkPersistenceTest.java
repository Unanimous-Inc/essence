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

import dev.essence.api.v2.events.discordlink.DiscordLinkStatusChangeEvent;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.core.IEssence;
import dev.essence.discordlink.rolesync.RoleSyncManager;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins when a link becomes real: the store tells the player, syncs their roles and fires the status event, so the
 * file that survives a kill has to hold the link before any of that runs.
 *
 * <p>{@code AccountStorage.add} only sets a dirty flag today and a scheduled task writes the file every ten seconds,
 * so between the two the player is told they are linked while the row exists nowhere but in memory: a crash or a stop
 * inside that window loses a link the roles still advertise, and nothing on disk can reconcile it. The second case
 * refuses the disk rather than stubbing the save, because a stubbed save proves the call order and not the write.</p>
 */
public class LinkPersistenceTest {

    private static final UUID PLAYER = UUID.fromString("7d1f8f34-1f6e-4a3f-9c3e-2b1a4f6d8e07");
    private static final String DISCORD_ID = "333333333333333333";

    @TempDir
    File dataFolder;

    private DiscordLink plugin;
    private AccountStorage storage;
    private AccountLinkManager accounts;
    private RoleSyncManager roleSync;

    @BeforeEach
    public void openStore() throws Exception {
        this.plugin = mock(DiscordLink.class);
        when(this.plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(this.plugin.getLogger()).thenReturn(Logger.getLogger("link-persistence-test"));
        final Server server = mock(Server.class);
        when(this.plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);
        when(this.plugin.getEss()).thenReturn(mock(IEssence.class));
        this.storage = new AccountStorage(this.plugin);
        this.roleSync = mock(RoleSyncManager.class);
        this.accounts = new AccountLinkManager(this.plugin, this.storage, this.roleSync);
    }

    @AfterEach
    public void closeStore() {
        this.storage.shutdown();
    }

    @Test
    public void aLinkIsOnDiskBeforeItIsAnnounced() throws Exception {
        final InteractionMember member = memberOf(DISCORD_ID);

        this.accounts.registerAccount(PLAYER, member, DiscordLinkStatusChangeEvent.Cause.SYNC_PLAYER);

        final String written = new String(Files.readAllBytes(new File(this.dataFolder, "accounts.json").toPath()),
                StandardCharsets.UTF_8);
        assertTrue(written.contains(PLAYER.toString()) && written.contains(DISCORD_ID),
                "the link was announced before any file held it: accounts.json reads " + written
                        + ", so a server killed inside the ten-second write window loses a link whose roles are already synced");
    }

    @Test
    public void aLinkTheDiskRefusesIsNotAnnounced() throws Exception {
        final File accountFile = new File(this.dataFolder, "accounts.json");
        assertTrue(accountFile.delete(), "the fixture could not clear the file it fills with a directory");
        assertTrue(accountFile.mkdir(), "the fixture could not refuse the disk at " + accountFile);
        final InteractionMember member = memberOf(DISCORD_ID);

        assertThrows(RuntimeException.class,
                () -> this.accounts.registerAccount(PLAYER, member, DiscordLinkStatusChangeEvent.Cause.SYNC_PLAYER),
                "a link whose file could not be written reported success: the player is told they are linked and the "
                        + "roles are synced for a row that no file holds");

        assertNull(this.storage.getDiscordId(PLAYER),
                "the refused link is still in memory, so every lookup in this process answers with a link that nothing "
                        + "on disk can confirm after a restart");
        verify(this.roleSync, never()).sync(any(UUID.class), any(String.class));
    }

    @Test
    public void aRefusedWriteLeavesTheAccountItEvictedInPlace() throws Exception {
        final UUID other = UUID.fromString("9b2c7d41-5e83-4f6a-8d17-3c9b0a2e5f68");
        this.storage.add(other, DISCORD_ID);
        final File accountFile = new File(this.dataFolder, "accounts.json");
        assertTrue(accountFile.delete(), "the fixture could not clear the file it fills with a directory");
        assertTrue(accountFile.mkdir(), "the fixture could not refuse the disk at " + accountFile);

        assertThrows(RuntimeException.class,
                () -> this.storage.add(PLAYER, DISCORD_ID),
                "a write the disk refused reported success");

        assertNull(this.storage.getDiscordId(PLAYER),
                "the player whose link was refused is still in memory");
        assertEquals(other, this.storage.getUUID(DISCORD_ID),
                "the player who already held that Discord account was dropped from memory by a write that never "
                        + "reached the disk, so this process and accounts.json disagree about who owns it");
    }

    private static InteractionMember memberOf(final String id) {
        final InteractionMember member = mock(InteractionMember.class);
        when(member.getId()).thenReturn(id);
        return member;
    }

}
