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
package dev.essence.core.channels;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Covers the chat channel guard: the module switch, per-channel permissions, the cooldown and repeat refusals,
 * local routing, and the {@code /channel} switch command.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ChannelsTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedConfig;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("channelWorld");
        this.server.addSimpleWorld("channelOtherWorld");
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

    @BeforeEach
    public void enableChannels() throws IOException {
        this.set("modules.channels.enabled", true);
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
    public void theChannelGuardStandsDownWhileTheModuleIsOff() throws Exception {
        this.set("modules.channels.enabled", false);
        this.set("chat.channels.global.permission", "essence.channel.local");

        final PlayerMock speaker = this.server.addPlayer("channelOffSpeaker");
        final AsyncPlayerChatEvent event = this.say(speaker, "hello");

        assertFalse(event.isCancelled(),
                "modules.channels.enabled is false, but the channel guard still cancelled a chat line");
        speaker.disconnect();
    }

    @Test
    public void aChannelPermissionRefusalNamesTheNodeAndCancelsTheLine() throws Exception {
        this.set("chat.channels.global.permission", "essence.channel.vip");

        final PlayerMock speaker = this.server.addPlayer("channelNoPerm");
        final AsyncPlayerChatEvent event = this.say(speaker, "hello");

        assertTrue(event.isCancelled(),
                "a player without essence.channel.vip still spoke in a channel that requires it");
        final String told = this.drain(speaker);
        assertTrue(told.contains("essence.channel.vip"),
                "the refusal did not name the permission node; the player was told: " + told);
        speaker.disconnect();
    }

    @Test
    public void aSecondLineInsideTheCooldownIsRefusedWithTheRemainingSeconds() throws Exception {
        this.set("chat.channels.global.cooldown-seconds", 30);

        final PlayerMock speaker = this.server.addPlayer("channelCooldown");
        final AsyncPlayerChatEvent first = this.say(speaker, "one");
        assertFalse(first.isCancelled(),
                "the first line in a channel with a 30 second cooldown was refused");

        final AsyncPlayerChatEvent second = this.say(speaker, "two");
        assertTrue(second.isCancelled(),
                "a second line sent right after the first was not refused by the cooldown");
        final String told = this.drain(speaker);
        assertTrue(told.contains("30"),
                "the cooldown refusal did not name the remaining seconds; the player was told: " + told);
        speaker.disconnect();
    }

    @Test
    public void theSameLineInsideTheRepeatWindowIsRefused() throws Exception {
        this.set("chat.channels.global.cooldown-seconds", 0);
        this.set("chat.channels.global.repeat-window-seconds", 30);

        final PlayerMock speaker = this.server.addPlayer("channelRepeat");
        final AsyncPlayerChatEvent first = this.say(speaker, "buying diamonds");
        assertFalse(first.isCancelled(),
                "the first line was refused before any repeat existed");

        final AsyncPlayerChatEvent second = this.say(speaker, "buying diamonds");
        assertTrue(second.isCancelled(),
                "the same message inside the repeat window was not refused");
        final String told = this.drain(speaker);
        assertTrue(told.contains("repeating"),
                "the repeat refusal did not say the line repeats; the player was told: " + told);
        speaker.disconnect();
    }

    @Test
    public void theLocalChannelStripsRecipientsInOtherWorlds() throws Exception {
        final PlayerMock speaker = this.server.addPlayer("channelLocalSpeaker");
        final PlayerMock sameWorld = this.server.addPlayer("channelLocalNear");
        final PlayerMock otherWorld = this.server.addPlayer("channelLocalFar");
        sameWorld.teleport(speaker.getLocation());
        otherWorld.teleport(this.server.getWorld("channelOtherWorld").getSpawnLocation());
        this.grant(speaker, "essence.channel");
        this.grant(speaker, "essence.channel.local");

        assertTrue(this.dispatch(speaker, "channel local"),
                "/channel local was refused for a player holding essence.channel and essence.channel.local");
        assertEquals("local", this.ess.getChannels().getSelected(this.ess.getUser(speaker).getUUID()),
                "/channel local did not select the local channel");

        final Set<Player> recipients = new HashSet<>();
        recipients.add(speaker);
        recipients.add(sameWorld);
        recipients.add(otherWorld);
        final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, "near me", recipients);
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(event);
        } finally {
            Essence.TESTING = true;
        }

        assertTrue(event.getRecipients().contains(sameWorld),
                "the local channel dropped a recipient standing in the sender's world");
        assertFalse(event.getRecipients().contains(otherWorld),
                "the local channel kept a recipient in another world");
        speaker.disconnect();
        sameWorld.disconnect();
        otherWorld.disconnect();
    }

    @Test
    public void theChannelCommandRefusesASwitchThePlayerHasNoPermissionFor() throws Exception {
        this.set("chat.channels.trade.permission", "essence.channel.vip");
        final PlayerMock speaker = this.server.addPlayer("channelSwitchDenied");
        this.grant(speaker, "essence.channel");

        this.dispatch(speaker, "channel trade");

        assertEquals("global", this.ess.getChannels().getSelected(this.ess.getUser(speaker).getUUID()),
                "a player without essence.channel.vip was switched into the trade channel");
        final String told = this.drain(speaker);
        assertTrue(told.contains("essence.channel.vip"),
                "the switch refusal did not name the permission node; the player was told: " + told);
        speaker.disconnect();
    }

    @Test
    public void theChannelCommandSwitchesAPermittedPlayerAndNamesTheChannel() throws Exception {
        final PlayerMock speaker = this.server.addPlayer("channelSwitchAllowed");
        this.grant(speaker, "essence.channel");
        this.grant(speaker, "essence.channel.trade");

        this.dispatch(speaker, "channel trade");

        final User user = this.ess.getUser(speaker);
        assertEquals("trade", this.ess.getChannels().getSelected(user.getUUID()),
                "/channel trade did not switch a permitted player into the trade channel");
        final String told = this.drain(speaker);
        assertTrue(told.contains("trade"),
                "the switch confirmation did not name the channel; the player was told: " + told);
        speaker.disconnect();
    }

    private void set(final String path, final Object value) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        config.save(file);
        this.ess.reload();
    }

    private void grant(final PlayerMock player, final String node) {
        assertNotNull(player.addAttachment(this.ess, node, true),
                "could not attach the permission node " + node);
    }

    private boolean dispatch(final PlayerMock speaker, final String command) {
        Essence.TESTING = false;
        try {
            return this.server.dispatchCommand(speaker, command);
        } finally {
            Essence.TESTING = true;
        }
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

    private String drain(final PlayerMock player) {
        final StringBuilder told = new StringBuilder();
        String line = player.nextMessage();
        while (line != null) {
            told.append(line).append('\n');
            line = player.nextMessage();
        }
        return told.toString();
    }
}
