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
package dev.essence.core;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the chat module's switch stops the mute hold and the ignore filter in the shared listener.
 *
 * <p>{@code EssencePlayerListener.onPlayerChat} is registered unconditionally (it is the plugin's shared listener),
 * while {@code config.yml} says the {@code chat} module owns chat formatting, {@code /msg}, {@code /ignore} and the
 * rest. With {@code modules.chat.enabled: false} the listener still cancelled a muted player's line and still stripped
 * ignored recipients.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ChatModuleOffListenerTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("chatOffWorld");
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void restoreConfig() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
        this.ess.reload();
    }

    @Test
    public void aMutedPlayerIsNotSilencedByTheSharedListenerWhileTheChatModuleIsOff() throws Exception {
        this.disableChatModule();

        final PlayerMock speaker = this.server.addPlayer("chatOffMuted");
        final User user = this.ess.getUser(speaker);
        user.setMuted(true);

        final AsyncPlayerChatEvent event = this.say(speaker, "hello");

        assertFalse(event.isCancelled(),
                "modules.chat.enabled is false, but the shared listener still cancelled a muted player's chat line");
        speaker.disconnect();
    }

    @Test
    public void anIgnoredPlayerIsNotStrippedFromRecipientsWhileTheChatModuleIsOff() throws Exception {
        this.disableChatModule();

        final PlayerMock speaker = this.server.addPlayer("chatOffIgnorer");
        final PlayerMock ignored = this.server.addPlayer("chatOffIgnored");
        final User speakerUser = this.ess.getUser(speaker);
        final User ignoredUser = this.ess.getUser(ignored);
        ignoredUser.setIgnoredPlayer(speakerUser, true);

        final Set<Player> recipients = new HashSet<>();
        recipients.add(speaker);
        recipients.add(ignored);
        final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, "hello", recipients);
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(event);
        } finally {
            Essence.TESTING = true;
        }

        assertTrue(event.getRecipients().contains(ignored),
                "modules.chat.enabled is false, but the shared listener still stripped an ignored recipient from chat");
        speaker.disconnect();
        ignored.disconnect();
    }

    private void disableChatModule() throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.chat.enabled", false);
        config.save(file);
        this.ess.reload();
    }

    private AsyncPlayerChatEvent say(final PlayerMock speaker, final String message) {
        final Set<Player> recipients = new HashSet<>();
        recipients.add(speaker);
        final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, message, recipients);
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(event);
        } finally {
            Essence.TESTING = true;
        }
        return event;
    }
}
