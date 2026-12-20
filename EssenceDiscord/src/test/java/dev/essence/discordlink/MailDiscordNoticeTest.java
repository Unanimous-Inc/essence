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

import dev.essence.api.v2.events.UserMailEvent;
import dev.essence.api.v2.services.discord.DiscordService;
import dev.essence.api.v2.services.discord.InteractionMember;
import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.IEssence;
import dev.essence.core.User;
import dev.essence.discordlink.listeners.LinkBukkitListener;
import dev.essence.legacy.api.IUser;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Pins that a mail whose Discord announcement failed is announced to the sender in game.
 *
 * <p>{@code LinkBukkitListener.onMail} ignored the future {@code sendPrivateMessage} answers with, so a private
 * message Discord refused - the recipient has DMs closed, or the guild does not allow it - left the sender believing
 * their mail was delivered and read. The mail itself is not lost: {@code MailServiceImpl#sendMail} writes the row
 * right after the event returns, so what did not arrive is the notification, and that is the only thing the sentence
 * may say.</p>
 *
 * <p>The mirror is pinned too: a private message that was accepted tells the player nothing, or every mail would
 * warn.</p>
 */
public class MailDiscordNoticeTest {

    private static final UUID RECIPIENT_ID = UUID.fromString("a91d4c72-6f38-4b05-9e17-8d2c6a3f4019");
    private static final UUID SENDER_ID = UUID.fromString("0f3d5c1e-4a51-4bd6-8f52-2c9b0f7e6d31");
    private static final String DISCORD_ID = "999999999999999999";
    private static final String RECIPIENT_NAME = "Alex";
    private static final String SENDER_NAME = "Steve";

    private InteractionMember member;
    private UserMailEvent event;
    private User sender;
    private LinkBukkitListener listener;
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
    public void openListener() {
        final DiscordLink plugin = mock(DiscordLink.class);
        final Logger logger = Logger.getLogger("mail-notice-test");
        logger.setUseParentHandlers(false);
        when(plugin.getLogger()).thenReturn(logger);
        this.handler.setLevel(Level.ALL);
        logger.addHandler(this.handler);

        final DiscordLinkSettings settings = mock(DiscordLinkSettings.class);
        when(settings.isRelayMail()).thenReturn(true);
        when(plugin.getSettings()).thenReturn(settings);

        final AccountLinkManager links = mock(AccountLinkManager.class);
        when(links.getDiscordId(RECIPIENT_ID)).thenReturn(DISCORD_ID);
        when(plugin.getLinkManager()).thenReturn(links);

        final DiscordService api = mock(DiscordService.class);
        when(plugin.getApi()).thenReturn(api);

        this.member = mock(InteractionMember.class);
        when(api.getMemberById(DISCORD_ID)).thenReturn(CompletableFuture.completedFuture(this.member));

        final IEssence core = mock(IEssence.class);
        when(plugin.getEss()).thenReturn(core);
        when(core.scheduleSyncDelayedTask(any(Runnable.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, Runnable.class).run();
            return 1;
        });
        this.sender = mock(User.class);
        final Player senderBase = mock(Player.class);
        when(senderBase.isOnline()).thenReturn(true);
        when(this.sender.getBase()).thenReturn(senderBase);
        when(core.getUser(SENDER_ID)).thenReturn(this.sender);

        final IUser recipient = mock(IUser.class);
        final Player base = mock(Player.class);
        when(base.getUniqueId()).thenReturn(RECIPIENT_ID);
        when(base.getName()).thenReturn(RECIPIENT_NAME);
        when(recipient.getBase()).thenReturn(base);
        final MailMessage message = mock(MailMessage.class);
        when(message.getSenderUUID()).thenReturn(SENDER_ID);
        when(message.getSenderUsername()).thenReturn(SENDER_NAME);
        when(message.getMessage()).thenReturn("meet me at spawn");
        this.event = mock(UserMailEvent.class);
        when(this.event.getRecipient()).thenReturn(recipient);
        when(this.event.getMessage()).thenReturn(message);

        this.listener = new LinkBukkitListener(plugin);
    }

    @Test
    public void aPrivateMessageThatWasRefusedIsAnsweredToTheSender() {
        when(this.member.sendPrivateMessage(anyString()))
                .thenReturn(CompletableFuture.completedFuture(Boolean.FALSE));

        this.listener.onMail(this.event);

        verify(this.sender).sendTl(eq("mailDiscordNoticeFailed"), eq(RECIPIENT_NAME));
        assertTrue(this.warning().contains(RECIPIENT_NAME) && this.warning().contains(SENDER_NAME),
                "the log line has to name the sender and the recipient so an operator can find the mail that was not"
                        + " announced; it read: " + this.warning());
    }

    @Test
    public void aPrivateMessageThatWasAcceptedTellsThePlayerNothing() {
        when(this.member.sendPrivateMessage(anyString()))
                .thenReturn(CompletableFuture.completedFuture(Boolean.TRUE));

        this.listener.onMail(this.event);

        verifyNoInteractions(this.sender);
        assertTrue(!this.warning().contains(RECIPIENT_NAME),
                "a mail whose Discord announcement landed warned the operator anyway: " + this.warning());
    }

    private String warning() {
        for (final LogRecord record : this.logged) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue() && record.getMessage() != null) {
                return record.getMessage();
            }
        }
        return "";
    }
}
