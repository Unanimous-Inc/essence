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
import org.junit.jupiter.api.BeforeEach;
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
 * Pins that {@code /tpall <player>} — the sweep an operator runs for somebody else — asks the mover for the destination
 * world's node, exactly as the self form does.
 *
 * <p>{@code Commandtpall:43} gated the world on {@code sender.getSender().equals(target.getBase())}, so the whole check
 * only ran when the sender was the player everybody was being sent to: with {@code /tpall <player>} an operator could
 * pull the server into a world none of the movers hold a node for, and the counted sentence had nothing to count. The
 * operator's own gate, {@code essence.tpall}, is unchanged and is not what these cases test — the command is dispatched
 * directly, so only the world node decides.</p>
 *
 * <p>The two cases are the two halves that catch a fix which simply swaps which side is asked: a mover without the node
 * stays put even though the destination player holds it, and a mover who holds it travels even though the destination
 * player does not. Teleports are refused at {@code PreTeleportEvent}, the seam {@code CommandtpposTest} uses, and the
 * listener records who was about to travel, because a mock server cannot carry the move through — the refusal is also
 * what keeps the counted sentence honest: nobody may be reported as teleported when the move never happened.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpallOperatorSweepAsksTheMoverTest {

    private static final String DESTINATION = "tpallOpDest";
    private static final String DESTINATION_NODE = "essence.worlds." + DESTINATION;

    private Essence ess;
    private ServerMock server;
    private World here;
    private World destination;
    private final List<PlayerMock> created = new ArrayList<>();
    private final List<String> attempted = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.here = this.server.addSimpleWorld("tpallOpHere");
        this.destination = this.server.addSimpleWorld(DESTINATION);

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);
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
    public void recordTeleports() {
        this.attempted.clear();
        this.server.getPluginManager().registerEvents(new RecordingTeleports(this.attempted), this.ess);
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        this.attempted.clear();
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aMoverWithoutTheDestinationNodeStaysPutWhenAnOperatorSweeps() throws Exception {
        final PlayerMock operator = this.online("tpallOpSender", this.destination, false);
        final PlayerMock target = this.online("tpallOpTarget", this.destination, true);
        final PlayerMock stuck = this.online("tpallOpStuck", this.here, false);

        this.runTpall(operator, target);

        final String said = this.said(operator);
        assertFalse(this.attempted.contains(stuck.getName()),
                "an operator's /tpall sent " + stuck.getName() + " into " + DESTINATION + ", a world they hold no node "
                        + "for, because the gate only ran when the sender was the destination player");
        assertTrue(said.contains(stuck.getName()),
                "the mover left behind was not named, so the operator cannot tell who is still standing in "
                        + this.here.getName() + ": [" + said + "]");
    }

    @Test
    public void aMoverWithTheDestinationNodeTravelsWhenAnOperatorSweeps() throws Exception {
        final PlayerMock operator = this.online("tpallOpBareSender", this.destination, false);
        final PlayerMock target = this.online("tpallOpBareTarget", this.destination, false);
        final PlayerMock allowed = this.online("tpallOpAllowed", this.here, true);

        this.runTpall(operator, target);

        final String said = this.said(operator);
        assertTrue(this.attempted.contains(allowed.getName()),
                allowed.getName() + " holds " + DESTINATION_NODE + " and was not sent, because the gate asked the "
                        + "player whose location is the destination instead of the player who travels");
        assertFalse(said.contains("no permission for that world"),
                "nothing was skipped, so the operator must not read a skipped count: [" + said + "]");
    }

    @Test
    public void aSweepThatMovesNobodyCountsWhatItMoved() throws Exception {
        final PlayerMock operator = this.online("tpallOpZeroSender", this.destination, false);
        final PlayerMock target = this.online("tpallOpZeroTarget", this.destination, true);
        this.online("tpallOpZeroStuck", this.here, false);

        this.runTpall(operator, target);

        final String said = this.said(operator);
        assertTrue(said.contains("Teleported 0 of 2"),
                "every move in this run was refused, so no player was teleported and the sentence must say so: ["
                        + said + "]");
        assertTrue(said.contains("of 1 teleport(s) were refused"),
                "the refused move was not counted, so the sender cannot tell a refusal from a skip: [" + said + "]");
    }

    private void runTpall(final PlayerMock operator, final PlayerMock target) throws Exception {
        final Commandtpall command = new Commandtpall();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, new CommandSource(this.ess, operator), "tpall", new String[]{target.getName()});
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

    private String said(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /**
     * Records who was about to be moved and refuses the move, so a teleport this mock server cannot finish never ends
     * the run and the count under test sees a settled refusal rather than a pending one.
     */
    private static final class RecordingTeleports implements Listener {

        private final List<String> attempted;

        RecordingTeleports(final List<String> attempted) {
            this.attempted = attempted;
        }

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.attempted.add(event.getTeleportee().getName());
            event.setCancelled(true);
        }
    }
}
