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
import dev.essence.legacy.api.events.teleport.TeleportRequestResponseEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tpdeny *} ends when another plugin cancels the response event.
 *
 * <p>{@code Commandtpdeny#denyAllRequests} loops on {@code getNextTpaRequest(false, true, false)} and skips a request
 * whose {@code TeleportRequestResponseEvent} was cancelled without removing it, so the same pending request is chosen
 * again on the next pass and the server thread never leaves the loop.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpdenyAllCancelledEventEndsTheSweepTest {

    private Essence ess;
    private ServerMock server;
    private World world;
    private CancellingResponses cancels;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tpdenyAllWorld");
        this.cancels = new CancellingResponses();
        this.server.getPluginManager().registerEvents(this.cancels, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        HandlerList.unregisterAll(this.cancels);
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
    public void aCancelledDenyEndsTheSweep() throws Exception {
        final PlayerMock invited = this.online("tpdenyAllInvited");
        final PlayerMock requester = this.online("tpdenyAllRequester");
        final User invitedUser = this.ess.getUser(invited);
        final User requesterUser = this.ess.getUser(requester);

        final Commandtpa tpa = new Commandtpa();
        tpa.setEssence(this.ess);
        tpa.run(this.server, requesterUser, "tpa", new String[] {invited.getName()});
        assertTrue(invitedUser.hasPendingTpaRequests(false, false),
                "the request was never queued on the invited player, so this case cannot show the sweep loop");

        final Commandtpdeny deny = new Commandtpdeny();
        deny.setEssence(this.ess);
        final Thread sweep = new Thread(() -> {
            try {
                deny.run(this.server, invitedUser, "tpdeny", new String[] {"*"});
            } catch (final Exception ignored) {
                // whatever the command throws once it returns is not what this case measures
            }
        }, "tpdeny-all-sweep");
        sweep.setDaemon(true);
        sweep.start();
        sweep.join(2000L);

        assertTrue(!sweep.isAlive(),
                "/tpdeny * never returned while a plugin cancelled the TeleportRequestResponseEvent: the request is"
                        + " left pending, so the sweep selects it again and the server thread spins on it");
    }

    private PlayerMock online(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(this.world, 12.5, 64.0, 12.5));
        this.created.add(player);
        return player;
    }

    /** Refuses every answer, the plugin cancellation the sweep has to survive. */
    private static final class CancellingResponses implements Listener {
        @EventHandler
        public void onResponse(final TeleportRequestResponseEvent event) {
            event.setCancelled(true);
        }
    }
}
