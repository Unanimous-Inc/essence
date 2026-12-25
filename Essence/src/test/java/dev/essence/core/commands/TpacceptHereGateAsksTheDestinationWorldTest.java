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
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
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
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that accepting a {@code /tpahere} request asks the accepter for the node of the world they are travelling to.
 *
 * <p>{@code Commandtpaccept:88} reads {@code !user.isAuthorized("essence.worlds." + user.getWorld().getName())} — the
 * accepter, in the accepter's **own** world — while the world they are about to enter is the requester's. The plain
 * {@code /tpa} branch one line down at {@code :92} gets both halves right, so the wrong branch refuses an accepter who
 * may enter the requester's world and waves through one who may not. The two cases are those two halves, driven through
 * the real {@code /tpahere} request that creates the pending accept.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so every node is
 * granted on a real attachment and {@code Essence.TESTING} is cleared while the commands run. Teleports are refused at
 * {@code PreTeleportEvent} (the seam {@code CommandtpposTest} uses) because a move this mock server cannot carry
 * through throws out of the dispatch, and {@code /tpaccept} ends by throwing {@code NoChargeException}, so the case
 * takes that throw as the command's normal exit the way the dispatcher does.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpacceptHereGateAsksTheDestinationWorldTest {

    private static final String REQUESTER_WORLD_NODE = "essence.worlds.tpacceptGateHere";
    private static final String ACCEPTER_WORLD_NODE = "essence.worlds.tpacceptGateElsewhere";

    private Essence ess;
    private ServerMock server;
    private World requesterWorld;
    private World accepterWorld;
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

        this.requesterWorld = this.server.addSimpleWorld("tpacceptGateHere");
        this.accepterWorld = this.server.addSimpleWorld("tpacceptGateElsewhere");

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
    public void anAccepterWhoMayEnterTheRequestersWorldIsNotRefused() {
        final PlayerMock requester = this.online("tpacceptGateRequester", this.requesterWorld, true, false);
        final PlayerMock accepter = this.online("tpacceptGateAllowed", this.accepterWorld, true, false);

        assertDoesNotThrow(() -> this.requestAndAccept(requester, accepter),
                "accepting a /tpahere was refused because the accepter lacks the node for the world they are already "
                        + "standing in, though they hold the node for the world they were travelling to");
        assertTrue(this.messages(accepter).contains("Teleport request accepted"),
                "the accepter holds the node for the world they were travelling to, so the request they accepted must "
                        + "be announced as accepted: [" + this.messages(accepter) + "]");
    }

    @Test
    public void anAccepterWhoMayNotEnterTheRequestersWorldIsRefused() throws Exception {
        final PlayerMock requester = this.online("tpacceptGateBareRequester", this.requesterWorld, true, false);
        final PlayerMock accepter = this.online("tpacceptGateStuck", this.accepterWorld, false, true);

        // /tpahere now refuses an unfulfillable request at request time, so the pending accept this case is about
        // can only exist if the traveller held the node when the request was made and lost it before accepting.
        final PermissionAttachment grant = accepter.addAttachment(this.ess, REQUESTER_WORLD_NODE, true);
        this.request(requester, accepter);
        grant.remove();

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.accept(accepter),
                "accepting a /tpahere was allowed although the accepter holds no node for the world they would "
                        + "enter, because the gate asked about the world they were already in");
        assertEquals("noPerm", refused.getTlKey(),
                "the accepter holds no node for the world they would enter, so the refusal must name that node rather "
                        + "than claim there is no pending request: " + refused.getTlKey());
        assertEquals(1, refused.getArgs().length,
                "the refusal names no node for the accepter to ask for: " + Arrays.toString(refused.getArgs()));
        assertEquals(REQUESTER_WORLD_NODE, refused.getArgs()[0],
                "the refusal names a node other than the requester's world: " + refused.getArgs()[0]);
        assertFalse(this.messages(accepter).contains("Teleport request accepted"),
                "the refusal is not an acceptance, but the accept had already been announced: ["
                        + this.messages(accepter) + "]");
    }

    private void request(final PlayerMock requester, final PlayerMock accepter) throws Exception {
        Essence.TESTING = false;
        try {
            final Commandtpahere tpahere = new Commandtpahere();
            tpahere.setEssence(this.ess);
            tpahere.run(this.server, this.ess.getUser(requester), "tpahere", new String[]{accepter.getName()});
        } finally {
            Essence.TESTING = true;
        }
    }

    private void requestAndAccept(final PlayerMock requester, final PlayerMock accepter) throws Exception {
        this.request(requester, accepter);
        this.accept(accepter);
    }

    private void accept(final PlayerMock accepter) throws Exception {
        Essence.TESTING = false;
        try {
            final Commandtpaccept tpaccept = new Commandtpaccept();
            tpaccept.setEssence(this.ess);
            try {
                tpaccept.run(this.server, this.ess.getUser(accepter), "tpaccept", new String[0]);
            } catch (final NoChargeException deferred) {
                // /tpaccept always ends this way; the dispatcher absorbs it, so the case does too.
            }
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final World world, final boolean requesterWorldNode,
                              final boolean accepterWorldNode) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
        player.addAttachment(this.ess, "essence.tpaccept", true);
        player.addAttachment(this.ess, "essence.tpahere", true);
        if (requesterWorldNode) {
            player.addAttachment(this.ess, REQUESTER_WORLD_NODE, true);
        }
        if (accepterWorldNode) {
            player.addAttachment(this.ess, ACCEPTER_WORLD_NODE, true);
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
