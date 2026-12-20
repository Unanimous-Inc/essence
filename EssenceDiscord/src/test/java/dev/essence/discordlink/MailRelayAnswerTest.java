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
import dev.essence.discordlink.listeners.LinkBukkitListener;
import dev.essence.legacy.api.IUser;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins what the mail relay does when the member behind a link cannot be reached: log a failed lookup, stay quiet about
 * a member who really left, and still deliver to one who is there.
 *
 * <p>{@code LinkBukkitListener.onMail} sent the private message inside a {@code thenAccept} with no null check and no
 * failure branch, so both misses were silent: a member the guild no longer has threw a {@code NullPointerException}
 * inside a future nothing observes, and a lookup that failed did not run at all. The player who wrote the mail from
 * Discord was told nothing in either case, and the server wrote nothing down either.</p>
 */
public class MailRelayAnswerTest {

    private static final UUID PLAYER = UUID.fromString("a91d4c72-6f38-4b05-9e17-8d2c6a3f4019");
    private static final String DISCORD_ID = "999999999999999999";

    private DiscordService api;
    private InteractionMember member;
    private UserMailEvent event;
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
        final Logger logger = Logger.getLogger("mail-relay-test");
        logger.setUseParentHandlers(false);
        when(plugin.getLogger()).thenReturn(logger);
        this.handler.setLevel(Level.ALL);
        logger.addHandler(this.handler);

        final DiscordLinkSettings settings = mock(DiscordLinkSettings.class);
        when(settings.isRelayMail()).thenReturn(true);
        when(plugin.getSettings()).thenReturn(settings);

        final AccountLinkManager links = mock(AccountLinkManager.class);
        when(links.getDiscordId(PLAYER)).thenReturn(DISCORD_ID);
        when(plugin.getLinkManager()).thenReturn(links);

        this.api = mock(DiscordService.class);
        when(plugin.getApi()).thenReturn(this.api);

        this.member = mock(InteractionMember.class);
        when(this.member.sendPrivateMessage(any(String.class)))
                .thenReturn(CompletableFuture.completedFuture(Boolean.TRUE));

        final IUser recipient = mock(IUser.class);
        final Player base = mock(Player.class);
        when(base.getUniqueId()).thenReturn(PLAYER);
        when(recipient.getBase()).thenReturn(base);
        final MailMessage message = mock(MailMessage.class);
        when(message.getSenderUsername()).thenReturn("Steve");
        when(message.getMessage()).thenReturn("meet me at spawn");
        this.event = mock(UserMailEvent.class);
        when(this.event.getRecipient()).thenReturn(recipient);
        when(this.event.getMessage()).thenReturn(message);

        this.listener = new LinkBukkitListener(plugin);
    }

    @AfterEach
    public void closeListener() {
        Logger.getLogger("mail-relay-test").removeHandler(this.handler);
    }

    @Test
    public void aLookupThatFailedIsReported() {
        final CompletableFuture<InteractionMember> failed = new CompletableFuture<>();
        failed.completeExceptionally(new IllegalStateException("503 Service Unavailable"));
        when(this.api.getMemberById(DISCORD_ID)).thenReturn(failed);

        this.listener.onMail(this.event);

        assertTrue(warnings().stream().anyMatch(line -> line.contains(PLAYER.toString())
                        && line.contains(DISCORD_ID)),
                "a mail notification whose member lookup failed was dropped without a word: the mail never reached "
                        + "Discord and the log said nothing, so nobody can tell a failed lookup from a member who is "
                        + "gone or a relay that is working. Logged: " + messages());
    }

    @Test
    public void aMemberWhoIsGoneIsNotAFault() {
        when(this.api.getMemberById(DISCORD_ID)).thenReturn(CompletableFuture.completedFuture(null));

        this.listener.onMail(this.event);

        assertEquals(0, warnings().size(),
                "a member the guild no longer has was reported as a fault: they left, there is nobody to send to, and a "
                        + "WARNING per mail would fill the log with a non-event. Logged: " + messages());
    }

    @Test
    public void aMemberWhoIsThereStillGetsTheMail() {
        when(this.api.getMemberById(DISCORD_ID)).thenReturn(CompletableFuture.completedFuture(this.member));

        this.listener.onMail(this.event);

        verify(this.member).sendPrivateMessage(any(String.class));
    }

    private List<String> warnings() {
        final List<String> out = new ArrayList<>();
        for (final LogRecord record : this.logged) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                out.add(String.valueOf(record.getMessage()));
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
