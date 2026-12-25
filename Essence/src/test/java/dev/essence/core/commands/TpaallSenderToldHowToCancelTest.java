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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the player who typed {@code /tpaall} is told how to cancel the requests it created.
 *
 * <p>{@code /tpa} and {@code /tpahere} both send the requester {@code typeTpacancel} beside the "request sent" line;
 * {@code Commandtpaall} sent nothing, so the requester of a sweep had no line telling them how to withdraw it.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpaallSenderToldHowToCancelTest {

    private Essence ess;
    private ServerMock server;
    private World world;
    private Commandtpaall command;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tpaallCancelWorld");
        this.command = new Commandtpaall();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowRealPermissions() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void theSenderOfASweepIsToldHowToCancel() throws Exception {
        final PlayerMock sender = this.online("tpaallCancelSender");
        final PlayerMock invited = this.online("tpaallCancelInvited");
        this.drain(invited);
        this.drain(sender);

        this.command.run(this.server, new CommandSource(this.ess, sender), "tpaall", new String[] {});

        final String invitedHeard = this.drain(invited);
        assertTrue(invitedHeard.contains("/tpaccept"),
                "the sweep never asked the other player, so this case cannot show the missing cancel line: ["
                        + invitedHeard + "]");
        final String senderHeard = this.drain(sender);
        assertTrue(senderHeard.contains("/tpacancel"),
                "the player who ran /tpaall created a pending request and was never told how to cancel it: ["
                        + senderHeard + "]");
    }

    @Test
    public void aSweepThatRequestedNobodySaysNothingAboutCancelling() throws Exception {
        final PlayerMock sender = this.online("tpaallLonelySender");
        this.drain(sender);

        this.command.run(this.server, new CommandSource(this.ess, sender), "tpaall", new String[] {});

        final String senderHeard = this.drain(sender);
        assertFalse(senderHeard.contains("/tpacancel"),
                "the player ran /tpaall with nobody else online, the sweep requested nobody, and they were told how to"
                        + " cancel requests that do not exist: [" + senderHeard + "]");
    }

    private PlayerMock online(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(this.world, 12.5, 64.0, 12.5));
        this.created.add(player);
        return player;
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
