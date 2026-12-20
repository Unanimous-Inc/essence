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

import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.core.IEssence;
import dev.essence.core.perm.PermissionsHandler;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import dev.essence.discordlink.rolesync.RoleSyncManager;
import dev.essence.core.User;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.requests.restaction.CacheRestAction;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what a member lookup answers when Discord refuses it: an exception, not "the guild has no such member".
 *
 * <p>{@code JDADiscordService.getMemberById} answered every JDA failure with null, and {@code RoleSyncManager} reads
 * null as "left the guild" — where {@code unlink-on-leave} defaults to true. A rate limit, a 5xx or a timeout during a
 * join sync therefore deleted the player's link from {@code accounts.json}: a transport error written down as a fact,
 * which only the player can undo by linking again. The same rule holds in the other direction, so the second half of
 * this class pins that a lookup which genuinely finds nobody still unlinks.</p>
 */
public class MemberLookupAnswerTest {

    private static final UUID PLAYER = UUID.fromString("e3c81f45-2a97-4d63-b1f8-5c40e7d92a16");
    private static final String DISCORD_ID = "888888888888888888";

    @TempDir
    File dataFolder;

    private JDADiscordService api;
    private Guild guild;
    private AccountStorage storage;
    private AccountLinkManager accounts;
    private RoleSyncManager roleSync;

    @BeforeEach
    public void openService() throws Exception {
        final DiscordLink plugin = mock(DiscordLink.class);
        when(plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("member-lookup-test"));
        final Server server = mock(Server.class);
        when(plugin.getServer()).thenReturn(server);
        when(server.isPrimaryThread()).thenReturn(false);

        final DiscordLinkSettings settings = mock(DiscordLinkSettings.class);
        when(settings.isUnlinkOnLeave()).thenReturn(true);
        when(settings.isRoleSyncRemoveGroups()).thenReturn(true);
        when(settings.isRoleSyncRemoveRoles()).thenReturn(true);
        when(settings.getRoleSyncGroups()).thenReturn(new HashMap<String, String>());
        when(settings.getRoleSyncRoles()).thenReturn(new HashMap<String, String>());
        when(plugin.getSettings()).thenReturn(settings);

        final IEssence ess = mock(IEssence.class);
        when(plugin.getEss()).thenReturn(ess);
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            invocation.<Runnable>getArgument(0).run();
            return null;
        });
        final PermissionsHandler permissions = mock(PermissionsHandler.class);
        when(permissions.getGroups(any(OfflinePlayer.class))).thenReturn(Collections.singletonList("moderator"));
        when(permissions.getGroups()).thenReturn(Collections.singletonList("moderator"));
        when(ess.getPermissionsHandler()).thenReturn(permissions);
        final User user = mock(User.class);
        when(user.getUUID()).thenReturn(PLAYER);
        when(ess.getUser(any(UUID.class))).thenReturn(user);
        when(ess.getUser(any(org.bukkit.entity.Player.class))).thenReturn(user);

        this.api = new JDADiscordService(mock(EssenceDiscord.class));
        this.guild = mock(Guild.class);
        final Field guildField = JDADiscordService.class.getDeclaredField("guild");
        guildField.setAccessible(true);
        guildField.set(this.api, this.guild);
        when(plugin.getApi()).thenReturn(this.api);

        this.storage = new AccountStorage(plugin);
        this.roleSync = new RoleSyncManager(plugin);
        this.accounts = new AccountLinkManager(plugin, this.storage, this.roleSync);
        when(plugin.getAccountStorage()).thenReturn(this.storage);
        when(plugin.getLinkManager()).thenReturn(this.accounts);
    }

    @AfterEach
    public void closeService() {
        this.storage.shutdown();
    }

    @Test
    public void aLookupDiscordRefusedAnswersExceptionally() {
        refuseLookup();

        final CompletableFuture<InteractionMember> answer = this.api.getMemberById(DISCORD_ID);

        assertTrue(answer.isCompletedExceptionally(),
                "a member lookup Discord refused was answered as \"the guild has no such member\": the failure is "
                        + "written down as a fact about the member, and every caller reads null as an absence. "
                        + "Exceptional=" + answer.isCompletedExceptionally() + " value="
                        + (answer.isDone() && !answer.isCompletedExceptionally() ? String.valueOf(answer.join()) : "-"));
    }

    @Test
    public void aLookupThatFindsNobodyAnswersNull() {
        answerLookupWith(null);

        final CompletableFuture<InteractionMember> answer = this.api.getMemberById(DISCORD_ID);

        assertFalse(answer.isCompletedExceptionally(),
                "a lookup that genuinely found nobody was answered as a failure: absence is the one thing null still "
                        + "means, and a caller that treats it as an error would stop unlinking members who left");
        assertNull(answer.join(), "a lookup that found nobody did not answer null");
    }

    @Test
    public void aLookupDiscordRefusedDuringASyncKeepsTheLink() {
        this.storage.add(PLAYER, DISCORD_ID);
        refuseLookup();

        this.roleSync.sync(PLAYER, DISCORD_ID);

        assertEquals(DISCORD_ID, this.storage.getDiscordId(PLAYER),
                "a rate limit during a join sync unlinked the player: the lookup failed, the sync read that as "
                        + "\"they left the guild\", and with unlink-on-leave at its default the link is gone from "
                        + "accounts.json. Only the player can undo that, by linking again.");
    }

    @Test
    public void aLookupThatFindsNobodyDuringASyncRemovesTheLink() {
        this.storage.add(PLAYER, DISCORD_ID);
        answerLookupWith(null);

        this.roleSync.sync(PLAYER, DISCORD_ID);

        assertNull(this.storage.getDiscordId(PLAYER),
                "a lookup that answered \"no such member\" left the link in place: a member who really left has to be "
                        + "unlinked, or unlink-on-leave stops meaning anything");
    }

    private void refuseLookup() {
        final CacheRestAction<Member> action = mock(CacheRestAction.class);
        when(this.guild.retrieveMemberById(DISCORD_ID)).thenReturn(action);
        doAnswer(invocation -> {
            invocation.<Consumer<Throwable>>getArgument(1).accept(new IllegalStateException("503 Service Unavailable"));
            return null;
        }).when(action).queue(any(), any());
    }

    private void answerLookupWith(final Member member) {
        final CacheRestAction<Member> action = mock(CacheRestAction.class);
        when(this.guild.retrieveMemberById(DISCORD_ID)).thenReturn(action);
        doAnswer(invocation -> {
            invocation.<Consumer<Member>>getArgument(0).accept(member);
            return null;
        }).when(action).queue(any(), any());
    }
}
