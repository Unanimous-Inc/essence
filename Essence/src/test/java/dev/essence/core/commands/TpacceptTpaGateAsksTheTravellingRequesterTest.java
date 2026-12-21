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
 * Pins that {@code /tpaccept} asks the <b>player who travels</b> for the node of the world they enter, on the plain
 * {@code /tpa} request.
 *
 * <p>{@code Commandtpaccept:92} read {@code !user.isAuthorized("essence.worlds." + requester.getWorld())} — the accepter,
 * in the requester's world. On a plain {@code /tpa} the requester is the one who moves, and the world they enter is the
 * accepter's, so that line decided the wrong question twice: an accepter who happened to hold the requester's world
 * admitted anyone, and an accepter who did not refused an accept they were not making. {@code Commandtpaccept:88}, the
 * {@code /tpahere} half, asks correctly — there the accepter travels, so {@code user} and {@code requester.getWorld()}
 * are the mover and the world they enter.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so every node is
 * granted on a real attachment and {@code Essence.TESTING} is cleared while the command runs. The teleport is refused at
 * {@code PreTeleportEvent}, the seam {@code TpHereRefusalTellsTheOperatorTest} uses, and the listener records who was
 * about to travel so a case can tell "accepted" from "silently dropped".</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpacceptTpaGateAsksTheTravellingRequesterTest {

    private static final String ACCEPTER_WORLD = "tpaAccHere";
    private static final String ACCEPTER_NODE = "essence.worlds." + ACCEPTER_WORLD;
    private static final String REQUESTER_WORLD = "tpaAccFar";
    private static final String REQUESTER_NODE = "essence.worlds." + REQUESTER_WORLD;

    private Essence ess;
    private ServerMock server;
    private World accepterWorld;
    private World requesterWorld;
    private Commandtpaccept command;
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

        this.accepterWorld = this.server.addSimpleWorld(ACCEPTER_WORLD);
        this.requesterWorld = this.server.addSimpleWorld(REQUESTER_WORLD);

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);

        this.command = new Commandtpaccept();
        this.command.setEssence(this.ess);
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
    public void aRequesterWithoutTheAccepterNodeCannotBeAcceptedIn() {
        final PlayerMock accepter = this.online("tpaAccHolder", this.accepterWorld, REQUESTER_NODE);
        final PlayerMock requester = this.online("tpaAccStuck", this.requesterWorld, "essence.tpa");
        this.request(accepter, requester);

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.accept(accepter, requester),
                "the requester holds no node for " + ACCEPTER_WORLD + " and was let in because the accepter held the "
                        + "requester's own world instead");
        assertEquals("noPendingRequest", refused.getTlKey(),
                "the refusal came back as something other than the refusal answer: " + refused.getTlKey());
        assertEquals(0, this.teleports.attempted().size(),
                "a teleport was attempted for a requester the gate refused: " + this.teleports.attempted());
    }

    @Test
    public void aRequesterHoldingTheAccepterNodeIsAcceptedIn() throws Exception {
        final PlayerMock accepter = this.online("tpaAccBare", this.accepterWorld);
        final PlayerMock requester = this.online("tpaAccAllowed", this.requesterWorld, "essence.tpa", ACCEPTER_NODE);
        this.request(accepter, requester);

        this.accept(accepter, requester);

        assertTrue(this.teleports.attempted().contains(requester.getName()),
                "the requester holds " + ACCEPTER_NODE + " and the accept was refused, because the gate asked the "
                        + "accepter for a world the accepter never enters: attempted " + this.teleports.attempted());
    }

    /**
     * Queues the request the way {@code /tpa} does: a plain request from {@code requester} to {@code accepter}, which
     * is the branch whose gate is under test, so the requester is the one who travels.
     */
    private void request(final PlayerMock accepter, final PlayerMock requester) {
        Essence.TESTING = false;
        try {
            this.ess.getUser(accepter).requestTeleport(this.ess.getUser(requester), false);
        } finally {
            Essence.TESTING = true;
        }
    }

    private void accept(final PlayerMock accepter, final PlayerMock requester) throws Exception {
        Essence.TESTING = false;
        try {
            try {
                this.command.run(this.server, this.ess.getUser(accepter), "tpaccept", new String[]{requester.getName()});
            } catch (final NoChargeException completed) {
                // /tpaccept ends an accept that went through by throwing this; the dispatcher absorbs it, so the
                // case does too. A refused accept throws its TranslatableException before reaching it.
            }
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final World world, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = world.getSpawnLocation();
        world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        this.created.add(player);
        return player;
    }

    /**
     * Records who was about to travel and refuses the move, so no case depends on a teleport this mock server cannot
     * carry through.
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
