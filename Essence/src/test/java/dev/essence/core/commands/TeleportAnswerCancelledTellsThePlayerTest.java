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

import dev.essence.api.v2.events.TeleportRequestResponseEvent;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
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
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /tpaccept} and {@code /tpdeny} tell the player when another plugin refuses the answer.
 *
 * <p>Both commands fire {@code TeleportRequestResponseEvent} and then return on a cancel with nothing said. For an
 * accept that leaves the request where it was; for a deny it leaves the request pending too, because
 * {@code removeTpaRequest} sits after the cancelled branch. The visible result is that the player who just typed
 * {@code /tpdeny} has answered a request that is still waiting: the requester keeps waiting for an answer that already
 * happened, and the request can be denied again or accepted later as though nobody had replied.
 *
 * <p>The request staying pending is the right state for a refusal - nothing happened, so nothing should be spent. What
 * is wrong is that nobody was told, so the state reads as an answered request. Each case proves the request really was
 * kept and then asserts the player was told why.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TeleportAnswerCancelledTellsThePlayerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtpaccept acceptCommand;
    private Commandtpdeny denyCommand;
    private RefusingAnswers refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tpaCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.acceptCommand = new Commandtpaccept();
        this.acceptCommand.setEssence(this.ess);
        this.denyCommand = new Commandtpdeny();
        this.denyCommand.setEssence(this.ess);
        this.refusals = new RefusingAnswers();
        this.server.getPluginManager().registerEvents(this.refusals, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.refusals != null) {
            HandlerList.unregisterAll(this.refusals);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandsTheirNodes() {
        Essence.TESTING = false;
        this.refusals.clear();
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void aRefusedDenyIsAnnouncedAndTheRequestIsStillWaiting() throws Exception {
        final PlayerMock acceptor = this.player("tpaDenyAcceptor", 10.5, 20.5);
        final PlayerMock requester = this.player("tpaDenyRequester", -20.5, 5.5);
        final User acceptorUser = this.ess.getUser(acceptor);
        acceptorUser.requestTeleport(this.ess.getUser(requester), false);
        this.refusals.refuse(acceptor.getName());
        this.drain(acceptor);

        this.runDeny(acceptorUser);

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a TeleportRequestResponseEvent, so this"
                + " case cannot show what a refused /tpdeny says");
        assertTrue(acceptorUser.hasPendingTpaRequests(false, false),
                "the harness spent the request before the answer was refused, so this case cannot show what a refused"
                        + " /tpdeny leaves behind");
        final String said = this.drain(acceptor);
        assertTrue(said.contains("another plugin refused it"),
                "the deny was refused by another plugin and the player was told nothing, so the request they just"
                        + " answered is still waiting and still reads as unanswered: the requester waits for a reply"
                        + " that already happened. Said: [" + said + "]");
    }

    @Test
    public void aRefusedAcceptIsAnnouncedAndTheRequestIsStillWaiting() throws Exception {
        final PlayerMock acceptor = this.player("tpaAcceptAcceptor", 10.5, 20.5);
        final PlayerMock requester = this.player("tpaAcceptRequester", -20.5, 5.5);
        final User acceptorUser = this.ess.getUser(acceptor);
        acceptorUser.requestTeleport(this.ess.getUser(requester), false);
        this.refusals.refuse(acceptor.getName());
        this.drain(acceptor);

        this.runAccept(acceptorUser);

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a TeleportRequestResponseEvent for the"
                + " accept, so this case cannot show what a refused /tpaccept says");
        assertTrue(acceptorUser.hasPendingTpaRequests(false, false),
                "the harness spent the request before the answer was refused, so this case cannot show what a refused"
                        + " /tpaccept leaves behind");
        final String said = this.drain(acceptor);
        assertTrue(said.contains("another plugin refused it"),
                "the accept was refused by another plugin and the player was told nothing, so they believe the teleport"
                        + " they accepted is on its way. Said: [" + said + "]");
    }

    private PlayerMock player(final String name, final double x, final double z) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(this.world, x, 64.0, z));
        this.attachments.add(player.addAttachment(this.ess, "essence.tpaccept", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.tpdeny", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.tpa", true));
        return player;
    }

    private void runAccept(final User acceptor) throws Exception {
        try {
            this.acceptCommand.run(this.server, acceptor, "tpaccept", new String[] {});
        } catch (final NoChargeException endsTheCommand) {
            // /tpaccept ends this way by design; the dispatcher swallows it, so a direct run has to as well.
        }
    }

    private void runDeny(final User acceptor) throws Exception {
        try {
            this.denyCommand.run(this.server, acceptor, "tpdeny", new String[] {});
        } catch (final NoChargeException endsTheCommand) {
            // See the note above.
        }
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

    /** Refuses the named player's answer to a teleport request the way another plugin would. */
    private static final class RefusingAnswers implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onResponse(final TeleportRequestResponseEvent event) {
            this.events++;
            if (event.getRequestee() != null && event.getRequestee().getBase() != null
                    && this.refused.contains(event.getRequestee().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private boolean sawAnEvent() {
            return this.events > 0;
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        private void clear() {
            this.refused.clear();
            this.events = 0;
        }
    }
}
