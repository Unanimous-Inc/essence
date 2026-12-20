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
package dev.essence.discord.commands;

import dev.essence.core.IEssence;
import dev.essence.core.User;
import dev.essence.discordlink.AccountLinkManager;
import dev.essence.discordlink.AccountStorage;
import dev.essence.discordlink.DiscordLink;
import dev.essence.discordlink.rolesync.RoleSyncManager;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what {@code /unlink} tells a player whose link store refused the removal.
 *
 * <p>{@code AccountStorage#remove} answers three states: {@code false} for a link that is not there, {@code true} for
 * one it removed, and an {@code UncheckedIOException} after putting the row back when the file could not be written.
 * {@code Commandunlink} read only the boolean, so the refusal escaped the command and the player was answered by the
 * command framework's internal error instead of a sentence — and nothing named the store at all.</p>
 *
 * <p>The mirror is pinned too: a removal the store accepts still answers {@code discordLinkUnlinked}, and a player with
 * no link still answers {@code discordLinkNoAccount}, so a fix that answers the same sentence on every path fails.</p>
 */
public class UnlinkRefusedAnswerTest {

    private static final UUID PLAYER = UUID.fromString("6f1c0b3e-2a4d-4f8b-9c1e-7d5a2b8e4c10");
    private static final String LINKED_DISCORD = "333333333333333333";

    @TempDir
    File dataFolder;

    private AccountStorage storage;
    private AccountLinkManager accounts;
    private Server server;
    private final List<String> answers = new ArrayList<>();

    @BeforeEach
    public void openStore() throws Exception {
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("unlink-refused-test"));
        this.server = mock(Server.class);
        when(plugin.getServer()).thenReturn(this.server);
        when(this.server.isPrimaryThread()).thenReturn(false);
        when(plugin.getEss()).thenReturn(mock(IEssence.class));
        this.storage = new AccountStorage(plugin);
        this.accounts = new AccountLinkManager(plugin, this.storage, mock(RoleSyncManager.class));
    }

    @AfterEach
    public void closeStore() {
        this.storage.shutdown();
    }

    @Test
    public void aRemovalTheStoreRefusedIsAnsweredAsAFailure() throws Exception {
        this.storage.add(PLAYER, LINKED_DISCORD);
        refuseTheStore();

        final User player = this.player();
        final boolean threw = this.runUnlink(player);

        assertFalse(threw, "/unlink threw out of the command on a refused store, so the player was answered by the"
                + " command framework's internal error and learned nothing about why their link is still there");
        assertEquals(1, this.answers.size(),
                "the player was answered " + this.answers.size() + " times for one refused removal: " + this.answers);
        assertEquals("errorWithMessage", this.answers.get(0),
                "/unlink told the player " + this.answers + " for a removal the store refused: AccountStorage#remove"
                        + " restores the row and throws, so this is not an absent link, and answering"
                        + " discordLinkNoAccount sends the player to /link again over a link that is still there");
    }

    @Test
    public void anAcceptedRemovalIsStillAnsweredAsUnlinked() throws Exception {
        this.storage.add(PLAYER, LINKED_DISCORD);

        this.runUnlink(this.player());

        assertEquals("discordLinkUnlinked", this.answers.isEmpty() ? "" : this.answers.get(0),
                "a removal the store accepted was not answered as unlinked: " + this.answers);
    }

    @Test
    public void aPlayerWithNoLinkIsStillAnsweredAsUnlinked() throws Exception {
        this.runUnlink(this.player());

        assertEquals("discordLinkNoAccount", this.answers.isEmpty() ? "" : this.answers.get(0),
                "a player with no link was answered " + this.answers + " instead of discordLinkNoAccount");
    }

    private boolean runUnlink(final User player) {
        final Commandunlink command = new Commandunlink();
        command.setEssenceModule(this.accounts);
        try {
            command.run(this.server, player, "unlink", new String[0]);
            return false;
        } catch (final RuntimeException refused) {
            return true;
        }
    }

    private User player() {
        final User player = mock(User.class);
        when(player.getUUID()).thenReturn(PLAYER);
        when(player.getBase()).thenReturn(null);
        doAnswer(invocation -> {
            this.answers.add(invocation.getArgument(0));
            return null;
        }).when(player).sendTl(anyString(), any(Object[].class));
        return player;
    }

    /** Replaces {@code accounts.json} with a directory, which the store's write cannot land on. */
    private void refuseTheStore() {
        final File accountFile = new File(this.dataFolder, "accounts.json");
        assertTrue(accountFile.delete(), "accounts.json could not be replaced, so no write is refused below");
        assertTrue(accountFile.mkdir(), "accounts.json could not be made a directory, so no write is refused below");
    }
}
