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
import net.dv8tion.jda.api.entities.channel.middleman.GuildChannel;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.requests.restaction.WebhookAction;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins that a webhook lookup Discord refuses answers the caller that is waiting on it.
 *
 * <p>The relay re-wire joins the future this returns on the primary thread, so a lookup whose error path only logs
 * leaves that join waiting with no timeout: the reload never finishes and the server stops answering. A refused
 * lookup answers {@code null} instead, which every caller already reads as "no webhook here, warn and fall back".</p>
 */
public class WebhookLookupAnswerTest {

    private static final long ANSWER_BOUND_SECONDS = 2L;

    @Test
    public void aRefusedWebhookLookupAnswersItsCaller() throws Exception {
        final TextChannel channel = mockChannel();
        final RestAction<List<Webhook>> retrieve = mockRestAction();
        when(channel.retrieveWebhooks()).thenReturn(retrieve);
        refuse(retrieve);

        assertAnswered(DiscordUtil.getOrCreateWebhook(channel, DiscordUtil.ADVANCED_RELAY_NAME));
        verify(channel).retrieveWebhooks();
    }

    @Test
    public void aRefusedWebhookCreationAnswersItsCaller() throws Exception {
        final TextChannel channel = mockChannel();
        final RestAction<List<Webhook>> retrieve = mockRestAction();
        when(channel.retrieveWebhooks()).thenReturn(retrieve);
        findNothing(retrieve);
        final WebhookAction create = mockWebhookAction();
        when(channel.createWebhook(DiscordUtil.CONSOLE_RELAY_NAME)).thenReturn(create);
        refuse(create);

        assertAnswered(DiscordUtil.getOrCreateWebhook(channel, DiscordUtil.CONSOLE_RELAY_NAME));
        verify(channel).createWebhook(DiscordUtil.CONSOLE_RELAY_NAME);
    }

    @Test
    public void aRefusedLookupIsReportedAsTheRetrieveCall() throws Exception {
        final TextChannel channel = mockChannel();
        final RestAction<List<Webhook>> retrieve = mockRestAction();
        when(channel.retrieveWebhooks()).thenReturn(retrieve);
        refuse(retrieve);

        final DiscordUtil.WebhookLookup answer = DiscordUtil.lookupWebhook(channel, DiscordUtil.ADVANCED_RELAY_NAME)
                .get(ANSWER_BOUND_SECONDS, TimeUnit.SECONDS);
        assertNull(answer.getWebhook(), "a refused lookup answers with no webhook, so the caller keeps the old relay");
        assertEquals(DiscordUtil.WebhookCall.RETRIEVE, answer.getRefusedCall(),
                "the operator is told which call Discord refused, not that the bot lacked a permission it holds");
    }

    @Test
    public void aRefusedCreationIsReportedAsTheCreateCall() throws Exception {
        final TextChannel channel = mockChannel();
        final RestAction<List<Webhook>> retrieve = mockRestAction();
        when(channel.retrieveWebhooks()).thenReturn(retrieve);
        findNothing(retrieve);
        final WebhookAction create = mockWebhookAction();
        when(channel.createWebhook(DiscordUtil.CONSOLE_RELAY_NAME)).thenReturn(create);
        refuse(create);

        final DiscordUtil.WebhookLookup answer = DiscordUtil.lookupWebhook(channel, DiscordUtil.CONSOLE_RELAY_NAME)
                .get(ANSWER_BOUND_SECONDS, TimeUnit.SECONDS);
        assertNull(answer.getWebhook(), "a refused creation answers with no webhook, so the caller keeps the old relay");
        assertEquals(DiscordUtil.WebhookCall.CREATE, answer.getRefusedCall(),
                "a refused creation and a refused lookup are different work and the operator is told which one failed");
    }

    @Test
    public void aChannelTheBotCannotManageIsNotReportedAsARefusal() throws Exception {
        final TextChannel channel = mockChannelWithoutWebhookPermission();

        final DiscordUtil.WebhookLookup answer = DiscordUtil.lookupWebhook(channel, DiscordUtil.CONSOLE_RELAY_NAME)
                .get(ANSWER_BOUND_SECONDS, TimeUnit.SECONDS);
        assertNull(answer.getWebhook(), "the lookup answers with no webhook when the bot may not manage them");
        assertNull(answer.getRefusedCall(), "Discord was never asked, so no call was refused");
        verify(channel, never()).retrieveWebhooks();
    }

    @Test
    public void aRefusedCallAndAnEmptyAnswerDoNotShareAKey() {
        assertEquals("discordErrorLoggerWebhookFailed", DiscordUtil.webhookAnswerKey(DiscordUtil.WebhookCall.RETRIEVE),
                "a refused lookup is reported as a call Discord refused, not as a permissions problem");
        assertEquals("discordErrorLoggerWebhookFailed", DiscordUtil.webhookAnswerKey(DiscordUtil.WebhookCall.CREATE),
                "a refused creation is reported the same way");
        assertEquals("discordErrorLoggerNoPerms", DiscordUtil.webhookAnswerKey(null),
                "the permissions line stays for the answer that never asked Discord");
    }

    private static void assertAnswered(final CompletableFuture<Webhook> lookup) {
        try {
            assertNull(lookup.get(ANSWER_BOUND_SECONDS, TimeUnit.SECONDS),
                    "a refused lookup answers with no webhook, so the caller warns and keeps the old relay");
        } catch (final TimeoutException e) {
            fail("a webhook lookup Discord refused never answered its caller: the future it returned is still pending "
                    + ANSWER_BOUND_SECONDS + " seconds later, so the /ess reload that joins it on the primary thread "
                    + "waits with no timeout and the server hangs instead of telling the operator the relay was left alone");
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            fail("interrupted while waiting for the webhook lookup to answer");
        } catch (final ExecutionException e) {
            fail("a refused lookup threw " + e.getCause() + " at its caller instead of answering with no webhook, "
                    + "which every caller reads as a fallback");
        }
    }

    private static TextChannel mockChannel() {
        return mockChannel(true);
    }

    private static TextChannel mockChannelWithoutWebhookPermission() {
        return mockChannel(false);
    }

    private static TextChannel mockChannel(final boolean canManageWebhooks) {
        final TextChannel channel = mock(TextChannel.class);
        final Guild guild = mock(Guild.class);
        final Member self = mock(Member.class);
        when(channel.getGuild()).thenReturn(guild);
        when(channel.getName()).thenReturn("relay");
        when(guild.getSelfMember()).thenReturn(self);
        when(self.hasPermission(any(GuildChannel.class), any(Permission[].class))).thenReturn(canManageWebhooks);
        return channel;
    }

    @SuppressWarnings("unchecked")
    private static RestAction<List<Webhook>> mockRestAction() {
        return mock(RestAction.class);
    }

    private static WebhookAction mockWebhookAction() {
        return mock(WebhookAction.class);
    }

    private static void refuse(final RestAction<?> action) {
        doAnswer(invocation -> {
            final Consumer<Throwable> failure = invocation.getArgument(1);
            failure.accept(new IllegalStateException("Discord answered 500"));
            return null;
        }).when(action).queue(any(), any());
    }

    private static void findNothing(final RestAction<List<Webhook>> action) {
        doAnswer(invocation -> {
            final Consumer<List<Webhook>> success = invocation.getArgument(0);
            success.accept(Collections.<Webhook>emptyList());
            return null;
        }).when(action).queue(any(), any());
    }
}
