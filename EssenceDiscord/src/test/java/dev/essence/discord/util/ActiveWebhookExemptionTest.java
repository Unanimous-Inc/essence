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
package dev.essence.discord.util;

import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Webhook;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.requests.RestAction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what {@link DiscordUtil#ACTIVE_WEBHOOKS} holds: the webhooks the plugin is using, and nothing it replaced.
 *
 * <p>The list is the whole of "ours" — {@code DiscordCommandDispatcher} exempts these ids from the bot-command-relay
 * gate and {@code DiscordListener} shows their messages — and it was only ever added to. A relay webhook the operator
 * deleted and that Essence created again left its old id in the list for the life of the process, so the exemption
 * list described webhooks that no longer exist. The second half of the case matters as much as the first: an id still
 * in use has to stay, or the prune is a purge that silently stops exempting a live relay.</p>
 */
public class ActiveWebhookExemptionTest {

    private static final String CHANNEL = "123450000000000001";
    private static final String OTHER_CHANNEL = "123450000000000002";
    private static final String NAME = DiscordUtil.CONSOLE_RELAY_NAME;
    private static final String FIRST = "111111111111111111";
    private static final String REPLACEMENT = "222222222222222222";
    private static final String ELSEWHERE = "333333333333333333";

    @BeforeEach
    public void clearExemptions() {
        DiscordUtil.ACTIVE_WEBHOOKS.clear();
    }

    @Test
    public void aWebhookReplacedInOneChannelIsForgotten() {
        final TextChannel channel = channel(CHANNEL);
        final RestAction<List<Webhook>> firstLookup = foundOnly(FIRST);
        when(channel.retrieveWebhooks()).thenReturn(firstLookup);
        DiscordUtil.lookupWebhook(channel, NAME).join();
        assertTrue(DiscordUtil.ACTIVE_WEBHOOKS.contains(FIRST),
                "the first webhook was never exempted, so the replacement below proves nothing");

        final RestAction<List<Webhook>> secondLookup = foundOnly(REPLACEMENT);
        when(channel.retrieveWebhooks()).thenReturn(secondLookup);
        DiscordUtil.lookupWebhook(channel, NAME).join();

        assertTrue(DiscordUtil.ACTIVE_WEBHOOKS.contains(REPLACEMENT), "the webhook now in use is not exempt");
        assertFalse(DiscordUtil.ACTIVE_WEBHOOKS.contains(FIRST),
                "the webhook this channel replaced is still exempt: the list is the whole of \"ours\" for the"
                        + " bot-command-relay gate, and an id nothing can use belongs on neither side of it."
                        + " The list held: " + DiscordUtil.ACTIVE_WEBHOOKS);
    }

    @Test
    public void aWebhookInAnotherChannelIsStillExempt() {
        final TextChannel channel = channel(CHANNEL);
        final RestAction<List<Webhook>> firstLookup = foundOnly(FIRST);
        when(channel.retrieveWebhooks()).thenReturn(firstLookup);
        DiscordUtil.lookupWebhook(channel, NAME).join();

        final TextChannel other = channel(OTHER_CHANNEL);
        final RestAction<List<Webhook>> otherLookup = foundOnly(ELSEWHERE);
        when(other.retrieveWebhooks()).thenReturn(otherLookup);
        DiscordUtil.lookupWebhook(other, NAME).join();

        assertTrue(DiscordUtil.ACTIVE_WEBHOOKS.contains(ELSEWHERE), "the second channel's webhook is not exempt");
        assertTrue(DiscordUtil.ACTIVE_WEBHOOKS.contains(FIRST),
                "replacing one channel's webhook un-exempted another channel's, which is still in use: the list held "
                        + DiscordUtil.ACTIVE_WEBHOOKS);
    }

    private static TextChannel channel(final String id) {
        final TextChannel channel = mock(TextChannel.class);
        when(channel.getId()).thenReturn(id);
        when(channel.getName()).thenReturn("console");
        final Guild guild = mock(Guild.class);
        final Member self = mock(Member.class);
        when(self.hasPermission(any(TextChannel.class), any(Permission.class))).thenReturn(true);
        when(guild.getSelfMember()).thenReturn(self);
        when(channel.getGuild()).thenReturn(guild);
        return channel;
    }

    /**
     * Builds the retrieve action for one webhook.
     *
     * <p>Called into a local rather than straight inside {@code when(...)}: building it stubs the webhook's own getters,
     * and Mockito reads an inner {@code when} opened inside an outer one as unfinished stubbing.</p>
     */
    private static RestAction<List<Webhook>> foundOnly(final String id) {
        final Webhook webhook = mock(Webhook.class);
        // getId() is a default method of ISnowflake; a mock answers it itself rather than computing it from
        // getIdLong(), so both are named here and the id the list stores is the string the product reads.
        when(webhook.getId()).thenReturn(id);
        when(webhook.getIdLong()).thenReturn(Long.parseLong(id));
        when(webhook.getName()).thenReturn(NAME);
        when(webhook.getToken()).thenReturn("token-" + id);
        return completing(Collections.singletonList(webhook));
    }

    /**
     * A retrieve action that answers with this list as soon as it is asked.
     *
     * <p>Stubbed on the abstract {@code queue(Consumer, Consumer)}, not the one-argument {@code queue(Consumer)}: that
     * one is a default method that answers by calling this one, and stubbing it leaves Mockito with a stub in progress
     * while the default body runs - {@code UnfinishedStubbingException} at whatever mock is touched next.</p>
     */
    @SuppressWarnings("unchecked")
    private static <T> RestAction<T> completing(final T value) {
        final RestAction<T> action = mock(RestAction.class);
        doAnswer(invocation -> {
            invocation.getArgument(0, Consumer.class).accept(value);
            return null;
        }).when(action).queue(any(Consumer.class), any(Consumer.class));
        return action;
    }
}
