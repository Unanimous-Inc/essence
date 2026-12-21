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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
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
 * Pins that {@code /tpall} asks for the {@code essence.worlds.*} node of the player it is about to move, in the world
 * that player is entering.
 *
 * <p>The gate read {@code target.isAuthorized("essence.worlds." + target.getWorld())} — the destination user, in their
 * own world — so the node every other teleport command reads was never asked of the player being moved: anyone could be
 * pulled into a world they hold no node for, and when the destination user happened not to hold the node for the world
 * they were standing in, every cross-world player was refused at once, including the ones who did hold it. The two cases
 * below are the two halves of that: a mover without the node stays put, and a mover who holds it travels even when the
 * destination user does not.</p>
 *
 * <p>The reply is the observable, because #692's sentence names exactly the players a run refused. {@code
 * User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so each case grants the nodes on
 * real attachments and clears {@code Essence.TESTING} while the command runs. Teleports are refused at
 * {@code PreTeleportEvent}, the seam {@code CommandtpposTest} uses, because a move this mock server cannot carry through
 * throws out of the dispatch; the command counts and names refused players before any move is attempted.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpallWorldGateAsksTheMoverTest {

    private static final String DESTINATION_NODE = "essence.worlds.tpallGateHere";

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

        this.here = this.server.addSimpleWorld("tpallGateHere");
        this.elsewhere = this.server.addSimpleWorld("tpallGateElsewhere");

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);

        this.server.getPluginManager().registerEvents(new RefusingTeleports(), this.ess);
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
    public void aMoverWithoutTheDestinationNodeStaysPut() throws Exception {
        final PlayerMock sender = this.online("tpallGateSender", this.here, true);
        final PlayerMock stuck = this.online("tpallGateStuck", this.elsewhere, false);
        this.online("tpallGateFree", this.elsewhere, true);

        this.runTpall(sender);

        final String said = this.messages(sender);
        assertTrue(said.contains("Teleported 0 of 2"),
                "the run moved a player the mock refused and reported it as moved, or said nothing at all: the player "
                        + "without the destination node was pulled into a world they hold no node for, and the sender "
                        + "read [" + said + "]");
        assertTrue(said.contains(stuck.getName()),
                "the player refused for the destination world was not named: [" + said + "]");
    }

    @Test
    public void aMoverWithTheNodeTravelsEvenWhenTheDestinationUserHasNone() throws Exception {
        final PlayerMock sender = this.online("tpallGateBareSender", this.here, false);
        final PlayerMock mover = this.online("tpallGateAllowed", this.elsewhere, true);

        this.runTpall(sender);

        final String said = this.messages(sender);
        assertFalse(said.contains("no permission for that world"),
                "the run refused a player who holds the destination node, because the destination user lacks it for "
                        + "their own world: [" + said + "]");
        assertTrue(said.contains("were refused"),
                "the run never attempted the move for " + mover.getName() + ", who holds the destination node, so the "
                        + "gate asked the wrong side: [" + said + "]");
    }

    private void runTpall(final PlayerMock sender) throws Exception {
        final Commandtpall command = new Commandtpall();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, new CommandSource(this.ess, sender), "tpall", new String[0]);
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

    /**
     * Refuses every teleport before it starts, so a move the mock server cannot finish never ends the run.
     */
    private static final class RefusingTeleports implements Listener {

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            event.setCancelled(true);
        }
    }
}
