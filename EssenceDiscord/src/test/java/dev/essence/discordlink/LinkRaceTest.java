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
import dev.essence.api.v2.services.discord.InteractionChannel;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.api.v2.services.discord.InteractionRole;
import dev.essence.discordlink.commands.discord.LinkInteractionCommand;
import dev.essence.core.IEssence;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what the store holds when one link code is redeemed twice for the same player.
 *
 * <p>The command asks whether the player is linked and then calls {@code registerAccount}, and nothing makes those
 * two steps atomic: two redemptions of one code can both see an unlinked player and both write, so the second one
 * rebinds them. The whole point of asking before writing is that the answer still holds when the write happens.</p>
 */
public class LinkRaceTest {

    private static final UUID PLAYER = UUID.fromString("4f6a2d18-3c7b-4e95-8a10-5d2e9f1c7b34");
    private static final String FIRST_DISCORD = "444444444444444444";
    private static final String SECOND_DISCORD = "555555555555555555";

    @TempDir
    File dataFolder;

    private AccountStorage storage;
    private AccountLinkManager accounts;

    @BeforeEach
    public void openStore() throws Exception {
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("link-race-test"));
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
    public void aCodeRedeemedTwiceLeavesOneLink() throws Exception {
        final String code = this.accounts.createCode(PLAYER);

        this.accounts.registerAccount(PLAYER, memberOf(FIRST_DISCORD), DiscordLinkStatusChangeEvent.Cause.SYNC_PLAYER);
        this.accounts.registerAccount(PLAYER, memberOf(SECOND_DISCORD), DiscordLinkStatusChangeEvent.Cause.SYNC_PLAYER);

        assertEquals(FIRST_DISCORD, this.storage.getDiscordId(PLAYER),
                "the second redemption of one code rebound the player: the check that the player is unlinked and the "
                        + "write that links them are not atomic, so both redemptions passed it and the loser is told "
                        + "nothing about it");
        assertEquals(1, this.storage.getRawStorageMap().size(),
                "the store holds " + this.storage.getRawStorageMap().size() + " mappings after one player redeemed "
                        + "one code twice");
    }

    @Test
    public void theSecondRedemptionIsToldItDidNotLink() throws Exception {
        final LinkInteractionCommand command = new LinkInteractionCommand(this.accounts);

        final RecordingEvent firstEvent = new RecordingEvent(memberOf(FIRST_DISCORD), this.accounts.createCode(PLAYER));
        command.onCommand(firstEvent);
        assertEquals(Collections.singletonList("discordCommandLinkLinked"), firstEvent.replies,
                "the first redemption was not answered as a link");

        final RecordingEvent secondEvent = new RecordingEvent(memberOf(SECOND_DISCORD), this.accounts.createCode(PLAYER));
        command.onCommand(secondEvent);

        assertEquals(Collections.singletonList("discordCommandLinkUuidLinked"), secondEvent.replies,
                "the second redemption answered " + secondEvent.replies + ": a refused link answered as a success "
                        + "tells the player their Discord account is linked when it is not");
        assertEquals(FIRST_DISCORD, this.storage.getDiscordId(PLAYER),
                "the refused redemption rebound the player anyway");
    }

    @Test
    public void aLostRaceIsAnsweredAsARefusalAndNeverAsASuccess() throws Exception {
        // The manager is stubbed to report the lost race because a single-threaded second redemption never reaches
        // the write: #406's isLinked guard catches it first. What is under test here is the mapping from the outcome
        // of the write to the answer the player gets, so the stub replaces the race, not the thing being asserted.
        final AccountLinkManager racing = mock(AccountLinkManager.class);
        when(racing.getPendingUUID("racecode")).thenReturn(PLAYER);
        when(racing.isLinked(PLAYER)).thenReturn(false);
        when(racing.isLinked(SECOND_DISCORD)).thenReturn(false);
        when(racing.tryRegisterAccount(eq(PLAYER), any(InteractionMember.class),
                any(DiscordLinkStatusChangeEvent.Cause.class))).thenReturn(false);

        final RecordingEvent event = new RecordingEvent(memberOf(SECOND_DISCORD), "racecode");
        new LinkInteractionCommand(racing).onCommand(event);

        assertEquals(Collections.singletonList("discordCommandLinkUuidLinked"), event.replies,
                "the redemption that lost the race answered " + event.replies + ": an answer other than the refusal "
                        + "tells the player their Discord account is linked when the write was refused");
    }

    private static InteractionMember memberOf(final String id) {
        final InteractionMember member = mock(InteractionMember.class);
        when(member.getId()).thenReturn(id);
        return member;
    }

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
