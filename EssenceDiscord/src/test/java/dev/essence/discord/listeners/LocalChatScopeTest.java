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

import dev.essence.api.v2.events.chat.LocalChatEvent;
import dev.essence.discord.DiscordSettings;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discord.JDADiscordService;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import dev.essence.discord.DiscordTestTeardown;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that the Essence chat path keeps a local message local unless {@code show-all-chat} says otherwise.
 *
 * <p>{@code EssenceChatListener} relayed every {@code LocalChatEvent} and {@code GlobalChatEvent} to Discord without
 * looking at who the message was for, while the Bukkit and Paper listeners both cancel the relay when the recipients
 * are not every online player and {@code show-all-chat} is off. On the path a server reaches by setting
 * {@code use-essence-events: true}, a local line heard by a few nearby players was posted to the public channel with
 * that switch at its default.</p>
 */
public class LocalChatScopeTest {

    private ServerMock server;
    private JDADiscordService jda;
    private DiscordSettings settings;
    private PlayerMock speaker;
    private EssenceChatListener listener;

    @BeforeEach
    public void openRelay() {
        this.server = MockBukkit.mock();
        this.jda = mock(JDADiscordService.class);
        final EssenceDiscord module = mock(EssenceDiscord.class);
        when(module.isEnabled()).thenReturn(true);
        when(this.jda.getPlugin()).thenReturn(module);
        this.settings = mock(DiscordSettings.class);
        when(this.jda.getSettings()).thenReturn(this.settings);

        this.speaker = this.server.addPlayer("Steve");
        this.server.addPlayer("Alex");
        this.listener = new EssenceChatListener(this.jda);
    }

    @AfterEach
    public void closeRelay() {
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
    public void aLocalLineIsNotRelayedWhenShowAllChatIsOff() {
        when(this.settings.isShowAllChat()).thenReturn(false);

        this.listener.onLocalChat(localLine(Collections.<Player>singleton(this.speaker)));
        this.server.getScheduler().performTicks(1);

        assertEquals(0, relays(), "a local chat line heard by a handful of nearby players was posted to the public "
                + "Discord channel with show-all-chat off: the Bukkit and Paper listeners both refuse that, and this is "
                + "the path a server reaches by setting use-essence-events: true, so the switch that exists to keep a "
                + "local message local does not apply to it. Lines relayed: " + relays());
    }

    @Test
    public void aLocalLineIsRelayedWhenShowAllChatIsOn() {
        when(this.settings.isShowAllChat()).thenReturn(true);

        this.listener.onLocalChat(localLine(Collections.<Player>singleton(this.speaker)));
        this.server.getScheduler().performTicks(1);

        assertEquals(1, relays(), "a local chat line was not relayed with show-all-chat on: the switch has to keep "
                + "meaning what it meant on the other two paths, and a fix that stops relaying local chat altogether "
                + "would pass the first case. Lines relayed: " + relays());
    }

    private int relays() {
        int count = 0;
        for (final org.mockito.invocation.Invocation invocation : org.mockito.Mockito.mockingDetails(this.jda)
                .getInvocations()) {
            if ("sendChatMessage".equals(invocation.getMethod().getName())) {
                count++;
            }
        }
        return count;
    }

    private LocalChatEvent localLine(final Set<Player> recipients) {
        return new LocalChatEvent(false, this.speaker, "%1$s: %2$s", "meet me at spawn", new HashSet<>(recipients), 100L);
    }
}
