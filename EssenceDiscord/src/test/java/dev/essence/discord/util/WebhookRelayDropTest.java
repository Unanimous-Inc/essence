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

import club.minnced.discord.webhook.receive.ReadonlyMessage;
import club.minnced.discord.webhook.send.WebhookMessage;
import club.minnced.discord.webhook.send.WebhookMessageBuilder;
import dev.essence.discord.EssenceDiscord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a relayed message which never reached Discord is not answered as sent.
 *
 * <p>{@link WebhookDispatcher#send} hands the caller a future for their message, and two of its paths complete that
 * future normally while nothing goes out: a full queue drops the oldest pending message and moves on, and a dispatcher
 * that has already closed answers every later send the same way. Both are counted nowhere an operator can see - the
 * drop counter is behind a getter nobody reads - so a burst of chat on a busy server loses lines and the only record of
 * it is a chat message a player says they sent.</p>
 */
public class WebhookRelayDropTest {

    private static final long WEBHOOK_ID = 1234567890L;

    private Handler handler;

    @Test
    public void aMessageTheQueueDropsIsNotAnsweredAsSent() {
        final WrappedWebhookClient client = mock(WrappedWebhookClient.class);
        when(client.getId()).thenReturn(WEBHOOK_ID);
        // Nothing drains in this case: the drain interval is half a second and the queue is filled in the same breath.
        when(client.send(any(WebhookMessage.class))).thenReturn(new CompletableFuture<ReadonlyMessage>());
        final WebhookDispatcher dispatcher = new WebhookDispatcher(client, 1);
        final List<String> warnings = recordWarnings();
        try {
            final CompletableFuture<ReadonlyMessage> first = dispatcher.send(message());
            final CompletableFuture<ReadonlyMessage> second = dispatcher.send(message());

            assertEquals(1, dispatcher.getTotalDropped(),
                    "the fixture never overflowed the queue, so this case says nothing about a drop: the drain took "
                            + "the first message before the second was offered");

            assertTrue(first.isCompletedExceptionally(),
                    "the queue dropped a pending relay message and answered its caller as if Discord had taken it: the "
                            + "dropped message's future is completed with null and nothing moves on from there, so a chat "
                            + "line that never reached Discord reads as delivered. done=" + first.isDone()
                            + " exceptional=" + first.isCompletedExceptionally()
                            + " secondPending=" + !second.isDone() + " warnings=" + warnings);

            assertTrue(warnings.stream().anyMatch(line -> line.toLowerCase().contains("drop")),
                    "nothing logged a relay message being dropped: the count sits behind a getter nothing reads, so no "
                            + "operator can learn that chat is being lost. warnings=" + warnings);
        } finally {
            stopRecordingWarnings();
            dispatcher.close();
        }
    }

    @Test
    public void aMessageSentAfterShutdownIsNotAnsweredAsSent() {
        final WrappedWebhookClient client = mock(WrappedWebhookClient.class);
        when(client.getId()).thenReturn(WEBHOOK_ID);
        when(client.send(any(WebhookMessage.class))).thenReturn(new CompletableFuture<ReadonlyMessage>());
        final WebhookDispatcher dispatcher = new WebhookDispatcher(client, 1);
        dispatcher.close();

        final CompletableFuture<ReadonlyMessage> afterClose = dispatcher.send(message());

        assertTrue(afterClose.isCompletedExceptionally(),
                "a relay message sent after the dispatcher closed was answered as sent: send() completes it with null "
                        + "and returns, so a plugin relaying during shutdown is told its message went out when nothing "
                        + "was ever queued. done=" + afterClose.isDone()
                        + " exceptional=" + afterClose.isCompletedExceptionally());
    }

    private static WebhookMessage message() {
        return new WebhookMessageBuilder().setContent("hello").build();
    }

    private List<String> recordWarnings() {
        final List<String> lines = Collections.synchronizedList(new ArrayList<String>());
        this.handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                    lines.add(record.getMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() throws SecurityException {
            }
        };
        this.handler.setLevel(Level.WARNING);
        EssenceDiscord.getWrappedLogger().addHandler(this.handler);
        return lines;
    }

    private void stopRecordingWarnings() {
        if (this.handler != null) {
            EssenceDiscord.getWrappedLogger().removeHandler(this.handler);
            this.handler = null;
        }
    }
}
