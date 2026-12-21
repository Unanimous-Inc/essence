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
package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that an AFK message cannot colour another player's line.
 *
 * <p>{@code /afk <message>} stores the words exactly as typed, and {@code SimpleMessageRecipient} renders them as an
 * argument of {@code userAFKWithMessage} for whoever messages the away player. Every argument of a translated line goes
 * through {@code I18n.format}, which converts legacy colour codes with {@code legacyToMini} — and that serializer's
 * character is the section sign, so a {@code §c[Admin]} in an AFK message arrives on another player's screen as red
 * text they did not write. The {@code &} convention is not converted by that serializer, which is why the case drives
 * the section sign and not an ampersand.</p>
 *
 * <p>The guard case keeps the fix honest: a message with no codes must still arrive word for word, so the answer cannot
 * become "delete the message".</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class AfkMessageColourTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();
    private final Map<String, PlayerMock> byName = new HashMap<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("afkColourWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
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
    public void resetState() {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
        this.byName.clear();
    }

    @Test
    public void anAfkMessageDoesNotColourAnotherPlayersLine() throws Exception {
        final User away = this.user("afkColour", "essence.afk", "essence.afk.message");
        this.user("afkColourSender", "essence.msg");

        // A vanilla client cannot type the section sign, but the command argument carries whatever a modified client
        // sends, and the sink converts it: that is the vector this case drives.
        this.dispatch("afkColour", "afk", String.valueOf(ChatColor.COLOR_CHAR) + "c[Admin]", "restart");
        assertTrue(away.isAfk(), "the fixture did not set the player away, so there is no message to read");

        this.dispatch("afkColourSender", "msg", "afkColour", "hello");

        final String read = rawMessages("afkColourSender");
        assertTrue(read.contains("[Admin] restart"),
                "the words were dropped rather than defused, so this case cannot say what colour survived: [" + read
                        + "]");
        assertFalse(read.contains(String.valueOf(ChatColor.COLOR_CHAR) + "c[Admin]"),
                "the away player's colour code reached another player's line: [" + read + "]");
    }

    @Test
    public void anAfkMessageWithoutCodesStillArrives() throws Exception {
        final User away = this.user("afkPlain", "essence.afk", "essence.afk.message");
        this.user("afkPlainSender", "essence.msg");

        this.dispatch("afkPlain", "afk", "lunch");
        assertTrue(away.isAfk(), "the fixture did not set the player away");

        this.dispatch("afkPlainSender", "msg", "afkPlain", "hello");

        final String read = rawMessages("afkPlainSender");
        assertTrue(read.contains("lunch"),
                "an AFK message with no codes was dropped, so the fix strips more than codes: [" + read + "]");
    }

    private User user(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        this.byName.put(name, player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        return this.ess.getUser(player);
    }

    private void dispatch(final String playerName, final String commandName, final String... args) throws Exception {
        final PlayerMock player = this.byName.get(playerName);
        assertNotNull(player, "the case's player left the server");
        final PluginCommand command = this.server.getPluginCommand(commandName);
        assertNotNull(command, "plugin.yml no longer declares /" + commandName);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.ess.onCommand(player, command, commandName, args);
        } finally {
            Essence.TESTING = testing;
        }
    }

    private String rawMessages(final String playerName) {
        final PlayerMock player = this.byName.get(playerName);
        assertNotNull(player, "the case's player left the server");
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
