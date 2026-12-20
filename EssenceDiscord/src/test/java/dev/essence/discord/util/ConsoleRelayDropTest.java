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
import dev.essence.discord.DiscordSettings;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import dev.essence.discord.DiscordTestTeardown;
import org.mockbukkit.mockbukkit.ServerMock;

import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a console relay line lost to backpressure does not take console relay down with it.
 *
 * <p>{@link ConsoleInjector} treats a failed send as a dead webhook: it logs {@code discordErrorWebhook} and removes
 * itself from the log4j root logger, closes the webhook and cancels its drain task. That is the right answer to a bad
 * token or a channel that no longer exists. It is the wrong answer to a full queue, which is backpressure: the
 * dispatcher has already logged the dropped line and its running count, and the next line should still go out.</p>
 *
 * <p>The drain is a scheduled task, so both cases wait for the send it makes and for the answer that follows, with a
 * bound that fails loudly: a case that asserted attachment without seeing the send would pass on a fixture where the
 * task never ran.</p>
 */
public class ConsoleRelayDropTest {

    private static final long ANSWER_BOUND_SECONDS = 5L;

    private ServerMock server;
    private JDADiscordService jda;
    private WebhookDispatcher webhook;
    private ConsoleInjector injector;
    private CountDownLatch sent;
    private final List<LogRecord> logged = Collections.synchronizedList(new ArrayList<LogRecord>());
    private final Handler handler = new Handler() {
        @Override
        public void publish(final LogRecord record) {
            logged.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() throws SecurityException {
        }
    };

    @BeforeEach
    public void openRelay() {
        this.server = MockBukkit.mock();
        this.jda = mock(JDADiscordService.class);
        this.webhook = mock(WebhookDispatcher.class);
        when(this.jda.getConsoleWebhook()).thenReturn(this.webhook);
        when(this.jda.getWebhookMessage(anyString()))
                .thenReturn(new WebhookMessageBuilder().setContent("line").build());
        when(this.jda.isDebug()).thenReturn(false);
        when(this.webhook.isShutdown()).thenReturn(false);

        final DiscordSettings settings = mock(DiscordSettings.class);
        when(settings.getConsoleLogLevel()).thenReturn(org.apache.logging.log4j.Level.ALL);
        when(settings.getConsoleFilters()).thenReturn(Collections.emptyList());
        when(settings.getConsoleFormat()).thenReturn(new MessageFormat("{2}"));
        when(this.jda.getSettings()).thenReturn(settings);

        final EssenceDiscord plugin = mock(EssenceDiscord.class);
        when(plugin.isEnabled()).thenReturn(true);
        when(this.jda.getPlugin()).thenReturn(plugin);

        this.sent = new CountDownLatch(1);
        this.handler.setLevel(Level.FINE);
        EssenceDiscord.getWrappedLogger().addHandler(this.handler);
    }

    @AfterEach
    public void closeRelay() {
        EssenceDiscord.getWrappedLogger().removeHandler(this.handler);
        if (this.injector != null) {
            this.injector.remove();
        }
        try {
            DiscordTestTeardown.settleAsyncWork(this.server);
        } finally {
            // Unmock even when the settle fails: a class that leaked work has to fail for itself, and an
            // unmock skipped here leaves the mock standing so the next class dies on "Already mocking" and
            // blames a class that did nothing wrong.
            MockBukkit.unmock();
        }
    }

    @Test
    public void aDroppedLineLeavesTheConsoleRelayUp() {
        this.failSendsWith(new RejectedExecutionException("the webhook queue is full"));
        this.injector = new ConsoleInjector(this.jda);

        this.injector.append(line("a line while the queue was full"));
        this.server.getScheduler().performTicks(60);
        awaitSent();

        assertTrue(await(() -> logged.stream().anyMatch(record -> record.getLevel() == Level.WARNING
                        && record.getMessage() != null && record.getMessage().contains("dropped"))),
                "a dropped console line was not logged at WARNING: the answer to it arrived, and nobody can read what "
                        + "happened. Logged: " + messages());
        assertTrue(attached(this.injector),
                "a console line dropped by a full queue unregistered the console injector: it is removed from the root "
                        + "logger and its webhook is closed, so a burst of server output ends console relay for the rest "
                        + "of the session. Backpressure is not a dead webhook. removed=" + this.injector.isRemoved());
    }

    @Test
    public void aBrokenWebhookStillTakesTheConsoleRelayDown() {
        this.failSendsWith(new IllegalStateException("401: Unauthorized"));
        this.injector = new ConsoleInjector(this.jda);

        this.injector.append(line("a line to a webhook that is gone"));
        this.server.getScheduler().performTicks(60);
        awaitSent();

        assertTrue(await(() -> !attached(this.injector)),
                "a send that failed because the webhook is broken left the console injector registered: a dead token "
                        + "or a deleted channel keeps the relay queueing lines forever. Logged: " + messages());
    }

    private void awaitSent() {
        try {
            assertTrue(this.sent.await(ANSWER_BOUND_SECONDS, TimeUnit.SECONDS),
                    "the console drain never sent the line this case queued, so nothing below was exercised");
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for the console drain", e);
        }
    }

    private static boolean await(final BooleanSupplier condition) {
        final long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(ANSWER_BOUND_SECONDS);
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            try {
                Thread.sleep(25L);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return condition.getAsBoolean();
    }

    private List<String> messages() {
        final List<String> out = new ArrayList<>();
        for (final LogRecord record : this.logged) {
            out.add(record.getLevel() + ": " + record.getMessage());
        }
        return out;
    }

    private void failSendsWith(final Throwable failure) {
        final CompletableFuture<ReadonlyMessage> failed = new CompletableFuture<>();
        failed.completeExceptionally(failure);
        when(this.webhook.send(any(WebhookMessage.class))).thenAnswer(invocation -> {
            this.sent.countDown();
            return failed;
        });
    }

    private static boolean attached(final ConsoleInjector injector) {
        return ((org.apache.logging.log4j.core.Logger) LogManager.getRootLogger()).getAppenders()
                .containsValue(injector);
    }

    private static LogEvent line(final String text) {
        return Log4jLogEvent.newBuilder()
                .setLevel(org.apache.logging.log4j.Level.INFO)
                .setLoggerName("dev.essence.test")
                .setMessage(new SimpleMessage(text))
                .build();
    }

    @Test
    public void aFullConsoleQueueIsVisibleAtTheDefaultLevel() {
        this.failSendsWith(new RejectedExecutionException("the webhook queue is full"));
        this.injector = new ConsoleInjector(this.jda);

        for (int i = 0; i < 500; i++) {
            this.injector.append(line("line " + i));
        }
        this.injector.append(line("the line that did not fit"));

        assertTrue(await(() -> logged.stream().anyMatch(record -> record.getLevel() == Level.WARNING
                        && record.getMessage() != null && record.getMessage().contains("dropped"))),
                "a console line dropped at the injector's own queue was logged below WARNING, or not at all: "
                        + "messageQueue.offer refusing the line logs only at fine and only under debug, so a busy "
                        + "console loses lines with nothing an operator can read. Logged: " + messages());
        assertTrue(attached(this.injector),
                "the console injector was unregistered by its own full queue: dropping a line is not a dead webhook");
    }
}
