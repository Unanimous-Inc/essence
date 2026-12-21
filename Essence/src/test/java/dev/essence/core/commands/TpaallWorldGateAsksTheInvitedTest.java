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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import org.bukkit.World;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tpaall} invites only the players who may enter the world they are being asked into.
 *
 * <p>{@code Commandtpaall.tpaAll} carried {@code /tpall}'s wrong subject: {@code !target.isAuthorized("essence.worlds." +
 * target.getWorld())} asks the destination user about the world they are standing in, so the node was never asked of the
 * player who would travel. A player with no right to the destination was invited and could accept; and when the
 * destination user happened to lack the node for their own world, nobody was invited at all. The invitation is the only
 * trace this command leaves — the invited player is the one told — so the case reads each player's own reply.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so the nodes are
 * granted on real attachments and {@code Essence.TESTING} is cleared while the command runs. A refusal is silent today
 * (the counted sentence is a separate unit), so the assertion is the absence of an invitation, not its wording.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpaallWorldGateAsksTheInvitedTest {

    private static final String DESTINATION_NODE = "essence.worlds.tpaallGateHere";

    private Essence ess;
    private ServerMock server;
    private World here;
    private World elsewhere;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.here = this.server.addSimpleWorld("tpaallGateHere");
        this.elsewhere = this.server.addSimpleWorld("tpaallGateElsewhere");

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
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
        Essence.TESTING = true;
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aPlayerWithoutTheDestinationNodeIsNotInvited() throws Exception {
        final PlayerMock sender = this.online("tpaallGateSender", this.here, true);
        final PlayerMock stuck = this.online("tpaallGateStuck", this.elsewhere, false);
        final PlayerMock invited = this.online("tpaallGateFree", this.elsewhere, true);

        this.runTpaall(sender);

        assertTrue(this.messages(invited).contains("has requested that you teleport"),
                "the player who holds the destination node was not invited: the run asked the wrong user for the node");
        assertFalse(this.messages(stuck).contains("has requested that you teleport"),
                "a player with no right to the destination world was invited and could accept, because the gate asked "
                        + "the destination user about their own world");
    }

    @Test
    public void aPlayerWithTheNodeIsInvitedEvenWhenTheDestinationUserHasNone() throws Exception {
        final PlayerMock sender = this.online("tpaallGateBareSender", this.here, false);
        final PlayerMock invited = this.online("tpaallGateAllowed", this.elsewhere, true);

        this.runTpaall(sender);

        assertTrue(this.messages(invited).contains("has requested that you teleport"),
                "nobody was invited, because the destination user lacks the node for the world they are standing in: "
                        + "that is the half an operator experiences as \"nobody can be invited today\"");
    }

    private void runTpaall(final PlayerMock sender) throws Exception {
        final Commandtpaall command = new Commandtpaall();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, new CommandSource(this.ess, sender), "tpaall", new String[0]);
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final World world, final boolean destinationNode) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
        if (destinationNode) {
            player.addAttachment(this.ess, DESTINATION_NODE, true);
        }
        this.created.add(player);
        return player;
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
