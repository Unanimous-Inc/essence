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
package dev.essence.discord.interactions.commands;

import dev.essence.api.v2.services.discord.InteractionChannel;
import dev.essence.api.v2.services.discord.InteractionEvent;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.api.v2.services.discord.InteractionRole;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what the Discord {@code /execute} interaction tells the user when the command it dispatched threw.
 *
 * <p>{@code ExecuteCommand#onCommand} answers {@code discordCommandExecuteReply} — "Executing command: ..." — and only
 * then hands the dispatch to the main thread, where the throw lands in the scheduler task: Bukkit logs it to the
 * console and the person who asked for the command, the one reader the claim was written for, is never told it failed.
 * The console record survives; the answer does not.</p>
 *
 * <p>The mirror is pinned too: a command that ran still answers exactly once, so a fix that answers an error on every
 * path fails here.</p>
 */
public class ExecuteFailureAnswerTest {

    private ServerMock server;
    private EssenceDiscord plugin;
    private final List<String> answers = new ArrayList<>();

    @BeforeEach
    public void mockServer() {
        this.server = MockBukkit.mock();
        this.plugin = mock(EssenceDiscord.class);
        when(this.plugin.getLogger()).thenReturn(Logger.getLogger("execute-failure-test"));
    }

    @AfterEach
    public void unmockServer() {
        // Not settled: the dispatch this class runs starts DiscordCommandSender's output timer, which only twenty
        // seconds of server time ends, so a settle fails on work the class started on purpose - and cancelling it from
        // here aborts the test instead, because that task is not one of MockBukkit's own (its UnimplementedOperation is
        // an assumption, so the case reads SKIPPED and the module stays green while testing nothing). Neither door is
        // this class's to close; DiscordCommandSender's javadoc is where the twenty seconds are explained.
        MockBukkit.unmock();
    }

    @Test
    public void aCommandThatThrewIsAnsweredAsAFailure() {
        this.register("boom", true);

        final Throwable escaped = this.runExecute("boom");

        assertEquals(2, this.answers.size(),
                "the Discord user who ran /execute was told " + this.answers + " for a command that threw"
                        + (escaped == null ? "" : " - the throw left the scheduler task as " + escaped
                        + ", which the console logs, so the user who was told the command was executing learned"
                        + " nothing about it failing"));
        assertEquals("errorWithMessage", this.answers.get(1),
                "the Discord user was answered " + this.answers + " for a command that threw: the first line claims it"
                        + " is executing, and nothing follows that claim with the failure");
    }

    @Test
    public void aCommandThatRanIsAnsweredOnce() {
        this.register("fine", false);

        this.runExecute("fine");

        assertEquals(1, this.answers.size(),
                "a command that ran was answered " + this.answers.size() + " times: " + this.answers);
        assertEquals("discordCommandExecuteReply", this.answers.get(0),
                "a command that ran was answered " + this.answers + " instead of discordCommandExecuteReply");
    }

    /**
     * Runs the interaction and ticks the scheduler, returning the throw a failing dispatch leaves behind — the red
     * names it instead of dying on it, so the run reads as the assertion rather than as a fixture fault.
     */
    private Throwable runExecute(final String command) {
        final JDADiscordService jda = mock(JDADiscordService.class);
        when(jda.getPlugin()).thenReturn(this.plugin);
        final RecordingEvent event = new RecordingEvent(command, this.answers);
        new ExecuteCommand(jda).onCommand(event);
        try {
            this.server.getScheduler().performTicks(2L);
            return null;
        } catch (final Throwable escaped) {
            return escaped;
        }
    }

    private void register(final String label, final boolean throwsOnExecute) {
        this.server.getCommandMap().register("essence", new Command(label) {
            @Override
            public boolean execute(final CommandSender sender, final String commandLabel, final String[] args) {
                if (throwsOnExecute) {
                    throw new IllegalStateException("'/" + label + "' is broken");
                }
                sender.sendMessage("ran " + label);
                return true;
            }
        });
    }

    /** The event Discord hands a command, recorded: {@code replyTl} is varargs, so only the keys are kept. */
    private static final class RecordingEvent implements InteractionEvent {
        private final String command;
        private final List<String> answers;

        private RecordingEvent(final String command, final List<String> answers) {
            this.command = command;
            this.answers = answers;
        }

        @Override
        public void reply(final String message) {
            this.answers.add(message);
        }

        @Override
        public void replyTl(final String tlKey, final Object... args) {
            this.answers.add(tlKey);
        }

        @Override
        public InteractionMember getMember() {
            return null;
        }

        @Override
        public String getStringArgument(final String key) {
            return "command".equals(key) ? this.command : null;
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
