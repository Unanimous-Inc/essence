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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /toggleshout on} is refused, in the chat gate's own words, for a player the gate will not let
 * shout.
 *
 * <p>{@code Commandtoggleshout#togglePlayer} flips the flag and announces {@code shoutEnabled} without ever asking
 * {@code essence.chat.shout}, which {@code plugin.yml} publishes with no default. Every line after the toggle is
 * resolved as a shout by {@code AbstractChatHandler#getChatType} and then refused by the type gate, so the player is
 * told the mode is on and then answered with "You don't have permission to shout" for every message they type.</p>
 *
 * <p>The mirror is pinned too: a player holding the node still gets the mode and the announcement.</p>
 */
public class CommandToggleshoutRefusalTest {

    private ServerMock server;
    private Essence ess;
    private PlayerMock player;

    @BeforeEach
    public void loadServer() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.player = this.server.addPlayer("shoutlessPlayer");
        this.ess.getUser(this.player);
    }

    @AfterEach
    public void unloadServer() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayerWithoutTheShoutNodeIsRefusedAndLeftUnshouting() throws Exception {
        Essence.TESTING = false;
        final User user = this.ess.getUser(this.player);

        this.runCommand(user, new String[] {"on"});

        assertFalse(user.isToggleShout(),
                "a player without essence.chat.shout was put into shout mode: every line they type from here is"
                        + " resolved as a shout by AbstractChatHandler#getChatType and refused by the type gate, so the"
                        + " toggle announces a mode the chat path will not serve");
        final String said = this.messages();
        assertTrue(said.contains("You don't have permission to shout"),
                "the player was told " + (said.isEmpty() ? "nothing" : said) + " when the toggle was refused: the"
                        + " refusal has to name the node in the sentence the chat gate itself uses, or the player"
                        + " cannot tell why shout mode is unavailable");
        assertFalse(said.contains("Shout mode"),
                "the player was told " + said + ": the announcement that the mode is on reached a player whose mode"
                        + " was refused, which is the claim this unit exists to remove");
    }

    @Test
    public void aPlayerHoldingTheShoutNodeIsToldTheModeIsOn() throws Exception {
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.chat.shout", true);
        final User user = this.ess.getUser(this.player);

        this.runCommand(user, new String[] {"on"});

        assertTrue(user.isToggleShout(),
                "a player holding essence.chat.shout asked for shout mode and was not put into it");
        assertTrue(this.messages().contains("Shout mode"),
                "the player holding the node was not told the mode was enabled");
    }

    /**
     * Runs the command the way the dispatcher does, through its own {@code run} overload, so the permission gate on
     * the command is not what refuses the case.
     */
    private void runCommand(final User user, final String[] args) throws Exception {
        final IEssenceCommand command = (IEssenceCommand) Essence.class.getClassLoader()
                .loadClass("dev.essence.core.commands.Commandtoggleshout").newInstance();
        command.setEssence(this.ess);
        try {
            command.run(this.server, user, "toggleshout", null, args);
        } catch (final NoChargeException ignored) {
            // The line is delivered before the charge is settled; nothing here reads the charge.
        }
    }

    private String messages() {
        final StringBuilder builder = new StringBuilder();
        String message = this.player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = this.player.nextMessage();
        }
        return builder.toString();
    }
}
