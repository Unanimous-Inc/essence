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
package dev.essence.discord.listeners;

import dev.essence.discord.DiscordSettings;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import dev.essence.discord.util.WebhookDispatcher;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.requests.restaction.MessageCreateAction;
import org.bukkit.command.Command;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a relayed command the server could not run at all answers the person who typed it.
 *
 * <p>{@code DiscordCommandDispatcher} dispatched the message through a Discord sender and, on the vanilla-listener
 * failure, through the console; anything else was rethrown inside the scheduled task, so it reached the server log and
 * nothing else. A refusal from the command itself is different and stays different: that one is answered by the command
 * through the same sender. This case is the other one — a dispatch that never happened.</p>
 */
public class CommandRelayFailureTest {

    private static final String CHANNEL_ID = "123450000000000000";
    private static final String AUTHOR = "Steve";

    private ServerMock server;
    private DiscordCommandDispatcher dispatcher;
    private MessageReceivedEvent event;
    private Message message;
    private MessageCreateAction reply;
    private Throwable escaped;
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

        final JDADiscordService jda = mock(JDADiscordService.class);
        final EssenceDiscord module = mock(EssenceDiscord.class);
        when(module.isEnabled()).thenReturn(true);
        when(jda.getPlugin()).thenReturn(module);
        final DiscordSettings settings = mock(DiscordSettings.class);
        when(settings.isConsoleBotCommandRelay()).thenReturn(false);
        when(jda.getSettings()).thenReturn(settings);
        when(jda.getConsoleWebhook()).thenReturn(mock(WebhookDispatcher.class));

        final MessageChannelUnion channel = mock(MessageChannelUnion.class);
        when(channel.getId()).thenReturn(CHANNEL_ID);
        final User author = mock(User.class);
        when(author.isBot()).thenReturn(false);
        when(author.getName()).thenReturn(AUTHOR);
        this.reply = mock(MessageCreateAction.class);
        this.message = mock(Message.class);
        when(this.message.getChannelType()).thenReturn(ChannelType.TEXT);
        when(this.message.reply(anyString())).thenReturn(this.reply);

        this.event = mock(MessageReceivedEvent.class);
        when(this.event.getMessage()).thenReturn(this.message);
        when(this.event.getChannel()).thenReturn(channel);
        when(this.event.getAuthor()).thenReturn(author);
        when(this.event.isWebhookMessage()).thenReturn(false);

        this.dispatcher = new DiscordCommandDispatcher(jda);
        this.dispatcher.setChannelId(CHANNEL_ID);

        this.handler.setLevel(Level.ALL);
        Logger.getLogger("EssenceDiscord").addHandler(this.handler);
    }

    @AfterEach
    public void closeRelay() {
        Logger.getLogger("EssenceDiscord").removeHandler(this.handler);
        // Not settled: the dispatch this class runs starts DiscordCommandSender's output timer, which only twenty
        // seconds of server time ends, so a settle fails on work the class started on purpose - and cancelling it from
        // here aborts the test instead, because that task is not one of MockBukkit's own (its UnimplementedOperation is
        // an assumption, so the case reads SKIPPED and the module stays green while testing nothing). Neither door is
        // this class's to close; DiscordCommandSender's javadoc is where the twenty seconds are explained.
        MockBukkit.unmock();
    }

    @Test
    public void aCommandThatCannotBeDispatchedIsAnsweredInTheChannel() {
        when(this.message.getContentRaw()).thenReturn("explode");
        registerFailing("explode", "explode failed hard");
        this.dispatcher.onMessageReceived(this.event);

        runOneTick();

        assertEquals(1, replies(), "a command the server could not dispatch was answered nowhere the person who typed "
                + "it could see: the CommandException was rethrown inside the scheduled task, so it reached the server "
                + "log and Discord showed the message doing nothing. Replies: " + replies() + ", escaped: " + this.escaped);
        assertTrue(warnings().stream().anyMatch(line -> line.contains(CHANNEL_ID) && line.contains(AUTHOR)),
                "the log did not name the channel and the author of the command that could not run: an operator reading "
                        + "it has no way to tell who typed what where. Logged: " + messages());
    }

    @Test
    public void aCommandThatFailsThroughTheVanillaFallbackIsAlsoAnswered() {
        when(this.message.getContentRaw()).thenReturn("vanish");
        registerFailing("vanish", "no such thing as a vanilla command listener here");
        this.dispatcher.onMessageReceived(this.event);

        runOneTick();

        assertEquals(1, replies(), "a command that failed through the vanilla fallback as well as through the Discord "
                + "sender was answered nowhere: both attempts have to be covered, or the fix only reports the first. "
                + "Replies: " + replies() + ", escaped: " + this.escaped);
    }

    /**
     * Runs the scheduled task and keeps whatever it threw instead of failing the case on the spot.
     *
     * <p>Without the fix the dispatcher's own exception leaves the task and the scheduler rethrows it, so a case that
     * lets it through would die on the exception rather than on the missing answer - and the missing answer is the
     * defect. Holding it here lets the assertion name it.</p>
     */
    private void runOneTick() {
        try {
            this.server.getScheduler().performTicks(1);
        } catch (final RuntimeException failure) {
            this.escaped = failure;
        }
    }

    /**
     * Registers a command that refuses to run.
     *
     * <p>The line carries no leading slash because {@code ServerMock#dispatchCommand} splits it verbatim and looks the
     * label up as written, where {@code CraftServer} strips a slash first; the person's message still starts with one,
     * and the label is what the dispatcher hands the server.</p>
     */
    private void registerFailing(final String label, final String reason) {
        this.server.getCommandMap().register("essencetest", new Command(label) {
            @Override
            public boolean execute(final CommandSender sender, final String commandLabel, final String[] args) {
                throw new CommandException(reason);
            }
        });
    }

    private int replies() {
        int count = 0;
        for (final org.mockito.invocation.Invocation invocation : org.mockito.Mockito.mockingDetails(this.message)
                .getInvocations()) {
            if ("reply".equals(invocation.getMethod().getName())) {
                count++;
            }
        }
        return count;
    }

    private List<String> warnings() {
        final List<String> out = new ArrayList<>();
        for (final LogRecord record : this.logged) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue() && record.getMessage() != null) {
                out.add(record.getMessage());
            }
        }
        return out;
    }

    private List<String> messages() {
        final List<String> out = new ArrayList<>();
        for (final LogRecord record : this.logged) {
            out.add(record.getLevel() + ": " + record.getMessage());
        }
        return out;
    }
}
