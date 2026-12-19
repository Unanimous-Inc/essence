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

import dev.essence.core.CommandSource;
import dev.essence.discord.JDADiscordService;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.requests.restaction.MessageCreateAction;
import org.bukkit.Server;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * What an operator is told when Discord refuses a broadcast.
 *
 * <p>{@code /discordbroadcast} queues the message and tells the sender it was sent on the next line, so the reply
 * outruns the only thing that decides whether it was: the REST call. A channel that passes {@code canTalk()} and then
 * refuses the send - a rate limit, a permission changed in between, a transient failure - leaves the operator reading
 * "Message sent to #staff" over a message nobody ever received, with nothing anywhere recording the difference.</p>
 */
public class DiscordBroadcastReplyTest {

    @Test
    public void aBroadcastDiscordRefusesIsNotReportedAsSent() throws Exception {
        final Server server = mock(Server.class);
        final TextChannel channel = mock(TextChannel.class);
        when(channel.canTalk()).thenReturn(true);
        when(channel.getName()).thenReturn("staff");

        final MessageCreateAction action = mock(MessageCreateAction.class);
        when(channel.sendMessage(anyString())).thenReturn(action);
        when(action.setAllowedMentions(any())).thenReturn(action);
        doAnswer(invocation -> {
            final Consumer<Throwable> refused = invocation.getArgument(1, Consumer.class);
            refused.accept(new IllegalStateException("discord refused the send"));
            return null;
        }).when(action).queue(any(Consumer.class), any(Consumer.class));

        final CommandSource sender = mock(CommandSource.class);
        when(sender.isAuthorized(anyString())).thenReturn(true);
        final List<String> keys = new ArrayList<>();
        doAnswer(invocation -> {
            keys.add(invocation.getArgument(0));
            return null;
        }).when(sender).sendTl(anyString(), any(Object[].class));
        doAnswer(invocation -> {
            keys.add(invocation.getArgument(0));
            return null;
        }).when(sender).sendTl(anyString());

        final Commanddiscordbroadcast command = new Commanddiscordbroadcast() {
            @Override
            protected JDADiscordService service() {
                return null;
            }

            @Override
            protected TextChannel channel(final JDADiscordService jda, final String name) {
                return channel;
            }

            @Override
            protected String render(final JDADiscordService jda, final String message) {
                return message;
            }

            @Override
            protected void onPrimaryThread(final JDADiscordService jda, final Runnable reply) {
                reply.run();
            }
        };
        command.run(server, sender, "discordbroadcast", new String[]{"staff", "the server restarts at eight"});

        assertFalse(keys.contains("discordbroadcastSent"),
                "/discordbroadcast told the operator the message was sent to #staff and Discord refused it: the reply is "
                        + "sent before the REST call has answered, so a refused broadcast reads as a delivered one and "
                        + "nothing records the difference. The operator was told: " + keys);
        assertTrue(keys.contains("discordbroadcastFailed"),
                "/discordbroadcast said nothing about a send Discord refused, so the operator has no way to learn the "
                        + "announcement never arrived. The operator was told: " + keys);
    }
}
