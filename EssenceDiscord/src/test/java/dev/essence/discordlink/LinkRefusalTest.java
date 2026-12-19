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

import dev.essence.api.v2.services.discord.InteractionChannel;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.api.v2.services.discord.InteractionRole;
import dev.essence.core.IEssence;
import dev.essence.discordlink.commands.discord.LinkInteractionCommand;
import dev.essence.discordlink.rolesync.RoleSyncManager;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what the Discord link command does when the player it was given a code for is already linked.
 *
 * <p>The link command guards only the Discord side of the pair: an account that is already linked is
 * turned away, but a player who is already linked is not. Any unlinked Discord account that has a code
 * for such a player therefore reaches {@code registerAccount}, which unbinds the player from their old
 * account without unsyncing the roles that account was granted. The cases below drive the command the
 * way Discord does and assert both halves: the refusal the player is owed, and that the store still
 * holds the account it held before.</p>
 */
public class LinkRefusalTest {

    private static final UUID PLAYER = UUID.fromString("3a1a5d24-6f70-4bd5-9f0f-6c1f6a0f4d21");
    private static final String LINKED_DISCORD = "111111111111111111";
    private static final String SECOND_DISCORD = "222222222222222222";

    @TempDir
    File dataFolder;

    private AccountStorage storage;
    private AccountLinkManager accounts;

    @BeforeEach
    public void openStore() throws Exception {
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("link-refusal-test"));
        final Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);
        // registerAccount reaches the core plugin for the user and for the task scheduler; a null there
        // throws out of the command in the red run and reads as a fixture fault instead of the assertion.
        when(plugin.getEss()).thenReturn(mock(IEssence.class));
        this.storage = new AccountStorage(plugin);
        this.accounts = new AccountLinkManager(plugin, this.storage, mock(RoleSyncManager.class));
    }

    @AfterEach
    public void closeStore() {
        this.storage.shutdown();
    }

    @Test
    public void aPlayerWhoIsAlreadyLinkedIsRefusedRatherThanRebound() throws Exception {
        this.storage.add(PLAYER, LINKED_DISCORD);
        final String code = this.accounts.createCode(PLAYER);

        final InteractionMember member = mock(InteractionMember.class);
        when(member.getId()).thenReturn(SECOND_DISCORD);
        final RecordingEvent event = new RecordingEvent(member, code);

        new LinkInteractionCommand(this.accounts).onCommand(event);

        final List<String> replies = event.replies;

        assertEquals(Collections.singletonList("discordCommandLinkUuidLinked"), replies,
                "a second Discord account spent a code for a player who is already linked, and the command answered "
                        + replies + ": the player is told they are linked to an account an administrator never approved, "
                        + "which is the whole of the bug");
        assertEquals(LINKED_DISCORD, this.storage.getDiscordId(PLAYER),
                "the refused link rebound the player to the new Discord account: the old link is gone from the store "
                        + "and nothing unsynced the roles it had been granted");
        assertNull(this.storage.getUUID(SECOND_DISCORD),
                "the second Discord account was written into the store although the link was refused");
    }

    /**
     * The event Discord hands a command, recorded rather than mocked: {@code replyTl} is varargs, and a
     * matcher that covers them is more machinery than a list of the keys the command answers with.
     */
    private static final class RecordingEvent implements InteractionEvent {
        private final InteractionMember member;
        private final String code;
        private final List<String> replies = new ArrayList<>();

        private RecordingEvent(final InteractionMember member, final String code) {
            this.member = member;
            this.code = code;
        }

        @Override
        public void reply(final String message) {
            this.replies.add(message);
        }

        @Override
        public void replyTl(final String tlKey, final Object... args) {
            this.replies.add(tlKey);
        }

        @Override
        public InteractionMember getMember() {
            return this.member;
        }

        @Override
        public String getStringArgument(final String key) {
            return "code".equals(key) ? this.code : null;
        }

        @Override
        public Long getIntegerArgument(final String key) {
            return null;
        }

        @Override
        public Boolean getBooleanArgument(final String key) {
            return null;
        }

        @Override
        public InteractionMember getUserArgument(final String key) {
            return null;
        }

        @Override
        public InteractionChannel getChannelArgument(final String key) {
            return null;
        }

        @Override
        public InteractionRole getRoleArgument(final String key) {
            return null;
        }

        @Override
        public String getChannelId() {
            return null;
        }
    }
}
