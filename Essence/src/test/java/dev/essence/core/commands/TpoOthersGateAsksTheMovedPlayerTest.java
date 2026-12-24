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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tpo <player> <toPlayer>} asks the <b>moved</b> player for the node of the world they are moved
 * into, and not the operator who typed it.
 *
 * <p>{@code Commandtpo:38} read {@code !user.isAuthorized("essence.worlds." + toPlayer.getWorld().getName())} while the
 * player that command moves is {@code target}. The one-argument branch of the same command ({@code :25}) asks the mover
 * correctly, so the two branches disagree: an operator can send a player into a world that player may not enter, and an
 * operator who lacks the node for the destination cannot send a player who holds it. The operator's own gate,
 * {@code essence.tp.others}, is unchanged and is granted in both cases here, so the only thing under test is the world
 * node.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so every node is
 * granted on a real attachment and {@code Essence.TESTING} is cleared while the command runs. Teleports are refused at
 * {@code PreTeleportEvent}, the seam {@code CommandtpposTest} uses, and the listener records who was about to travel so
 * a case can tell "sent" from "silently dropped".</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpoOthersGateAsksTheMovedPlayerTest {

    private static final String DESTINATION = "tpoOthersDest";
    private static final String DESTINATION_NODE = "essence.worlds." + DESTINATION;

    private Essence ess;
    private ServerMock server;
    private World from;
    private World destination;
    private RecordingTeleports teleports;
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

        this.from = this.server.addSimpleWorld("tpoOthersFrom");
        this.destination = this.server.addSimpleWorld(DESTINATION);

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);

        this.teleports = new RecordingTeleports();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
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
    public void forgetTeleports() {
        this.teleports.clear();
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
    public void aMovedPlayerWithoutTheDestinationNodeIsRefused() {
        final PlayerMock operator = this.operator("tpoOthersOperator", true);
        final PlayerMock moved = this.online("tpoOthersStuck", this.from, false);
        final PlayerMock toPlayer = this.online("tpoOthersDestBare", this.destination, false);

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.runTpo(operator, moved, toPlayer),
                "a player was sent into a world they hold no node for, because the gate asked the operator instead of "
                        + "the player being moved");
        assertEquals("noPerm", refused.getTlKey(),
                "the refusal came back as something other than the missing-permission answer: " + refused.getTlKey());
        assertEquals(0, this.teleports.attempted().size(),
                "a teleport was attempted for a player the gate refused: " + this.teleports.attempted());
    }

    @Test
    public void aMovedPlayerWhoHoldsTheDestinationNodeIsSentEvenWhenTheOperatorDoesNot() throws Exception {
        final PlayerMock operator = this.operator("tpoOthersBareOperator", false);
        final PlayerMock moved = this.online("tpoOthersAllowed", this.from, true);
        final PlayerMock toPlayer = this.online("tpoOthersDestPlayer", this.destination, false);

        this.runTpo(operator, moved, toPlayer);

        assertTrue(this.teleports.attempted().contains(moved.getName()),
                "the operator was refused for a destination world only the moved player holds a node for: attempted "
                        + this.teleports.attempted());
    }

    /**
     * A refused move tells the operator too, not only the player who stayed where they were: the operator who typed
     * {@code /tpo <player> <toPlayer>} has no other signal that the move did not happen.
     */
    @Test
    public void aRefusedMoveTellsTheOperatorAsWellAsTheMovedPlayer() throws Exception {
        final PlayerMock operator = this.operator("tpoRefusedOperator", true);
        final PlayerMock moved = this.online("tpoRefusedMoved", this.from, true);
        final PlayerMock toPlayer = this.online("tpoRefusedDest", this.destination, false);
        drain(operator);
        drain(moved);

        this.runTpo(operator, moved, toPlayer);

        final String movedHeard = drain(moved);
        assertTrue(movedHeard.contains("did not happen"),
            "the moved player was not told that the teleport was refused: [" + movedHeard + "]");
        final String operatorHeard = drain(operator);
        assertTrue(operatorHeard.contains("did not happen"),
            "the operator typed /tpo and the move was refused, yet the operator was told nothing, so they cannot tell"
                + " it from a move that worked: [" + operatorHeard + "]");
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    private void runTpo(final PlayerMock operator, final PlayerMock moved, final PlayerMock toPlayer) throws Exception {
        final Commandtpo command = new Commandtpo();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, this.ess.getUser(operator), "tpo",
                    new String[]{moved.getName(), toPlayer.getName()});
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock operator(final String name, final boolean destinationNode) {
        final PlayerMock player = this.online(name, this.from, destinationNode);
        player.addAttachment(this.ess, "essence.tp.others", true);
        return player;
    }

    private PlayerMock online(final String name, final World world, final boolean destinationNode) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = world.getSpawnLocation();
        world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        if (destinationNode) {
            player.addAttachment(this.ess, DESTINATION_NODE, true);
        }
        this.created.add(player);
        return player;
    }

    /**
     * Records who was about to be moved and refuses the move, so a case never depends on a teleport this mock server
     * cannot carry through, and "sent" is observed rather than inferred from a silent return.
     */
    private static final class RecordingTeleports implements Listener {

        private final List<String> attempted = new ArrayList<>();

        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreTeleport(final PreTeleportEvent event) {
            this.attempted.add(event.getTeleportee().getName());
            event.setCancelled(true);
        }

        private List<String> attempted() {
            return this.attempted;
        }

        private void clear() {
            this.attempted.clear();
        }
    }
}
