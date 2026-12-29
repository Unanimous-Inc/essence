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
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.permissions.PermissionAttachment;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the one shape every cooldown refusal uses for the time left: a compact {@code 1m 5s} label rather than
 * words or a bare count, whichever command the player hits it in.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CooldownTimeLeftTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private int serial;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("cooldownWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void restoreTheShippedConfig() throws Exception {
        Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        this.ess.reload();
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
    }

    @Test
    public void theChannelCooldownNamesTheTimeLeftAsMinutesAndSeconds() throws Exception {
        this.set("chat.channels.global.cooldown-seconds", 30);
        final PlayerMock speaker = this.player("cdt_channel");
        this.say(speaker, "one");

        this.say(speaker, "two");

        final String said = this.drain(speaker);
        assertTrue(said.contains("30s"),
                "the channel cooldown did not name the time left as 30s: " + said);
        assertFalse(said.contains("seconds"),
                "the channel cooldown still spelled out seconds instead of the shared format: " + said);
    }

    @Test
    public void theHealCooldownNamesTheTimeLeftAsMinutesAndSeconds() throws Exception {
        this.set("heal-cooldown", 65);
        final PlayerMock healer = this.player("cdt_heal");
        this.dispatch(healer, "heal");

        this.dispatch(healer, "heal");

        final String said = this.drain(healer);
        assertTrue(said.contains("1m"),
                "the heal cooldown did not name the time left in minutes: " + said);
        assertFalse(said.contains("minute") || said.contains("second"),
                "the heal cooldown still spelled out the duration in words: " + said);
    }

    @Test
    public void theReportCooldownNamesTheTimeLeftAsMinutesAndSeconds() throws Exception {
        this.set("reports.cooldown-seconds", 65);
        final PlayerMock reporter = this.player("cdt_reporter");
        final PlayerMock target = this.player("cdt_reported");
        this.dispatch(reporter, "report " + target.getName() + " griefing");

        this.dispatch(reporter, "report " + target.getName() + " griefing again");

        final String said = this.drain(reporter);
        assertTrue(said.contains("1m"),
                "the report cooldown did not name the time left in minutes: " + said);
        assertFalse(said.contains("minute") || said.contains("second"),
                "the report cooldown still spelled out the duration in words: " + said);
    }

    @Test
    public void theTicketCooldownNamesTheTimeLeftAsMinutesAndSeconds() throws Exception {
        this.set("tickets.cooldown-seconds", 65);
        final PlayerMock opener = this.player("cdt_ticket");
        this.dispatch(opener, "ticket create a first ticket");

        this.dispatch(opener, "ticket create a second ticket");

        final String said = this.drain(opener);
        assertTrue(said.contains("1m"),
                "the ticket cooldown did not name the time left in minutes: " + said);
        assertFalse(said.contains("minute") || said.contains("second"),
                "the ticket cooldown still spelled out the duration in words: " + said);
    }

    @Test
    public void theCommandCooldownNamesTheTimeLeftAsMinutesAndSeconds() throws Exception {
        this.set("command-cooldowns.list", 65);
        final PlayerMock runner = this.player("cdt_command");
        this.command(runner, "/list");

        final PlayerCommandPreprocessEvent second = this.command(runner, "/list");
        assertTrue(second.isCancelled(), "the second /list inside the command cooldown was not refused");

        final String said = this.drain(runner);
        assertTrue(said.contains("1m"),
                "the command cooldown did not name the time left in minutes: " + said);
        assertFalse(said.contains("minute") || said.contains("second"),
                "the command cooldown still spelled out the duration in words: " + said);
    }

    @Test
    public void theDeathBanStatusNamesTheTimeLeftAsMinutesAndSeconds() throws Exception {
        final PlayerMock banned = this.player("cdt_death");
        this.ess.getDeaths().ban(banned.getUniqueId(), System.currentTimeMillis() + 65_000L);

        this.dispatch(banned, "death status");

        final String said = this.drain(banned);
        assertTrue(said.contains("1m"),
                "the death ban status did not name the time left in minutes: " + said);
        assertFalse(said.contains("minute") || said.contains("second"),
                "the death ban status still spelled out the duration in words: " + said);
    }

    private PlayerMock player(final String name) {
        final PlayerMock player = this.server.addPlayer(name + ++this.serial);
        this.attachments.add(player.addAttachment(this.ess, "essence.channel", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.heal", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.report", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.ticket", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.list", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.death", true));
        return player;
    }

    private void set(final String path, final Object value) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        config.save(file);
        this.ess.reload();
    }

    private void dispatch(final PlayerMock player, final String command) {
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, command);
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerCommandPreprocessEvent command(final PlayerMock player, final String line) {
        final PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent(player, line);
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(event);
        } finally {
            Essence.TESTING = true;
        }
        return event;
    }

    private void say(final PlayerMock speaker, final String message) {
        final Set<Player> recipients = new HashSet<>();
        recipients.add(speaker);
        final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, message, recipients);
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(event);
        } finally {
            Essence.TESTING = true;
        }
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
