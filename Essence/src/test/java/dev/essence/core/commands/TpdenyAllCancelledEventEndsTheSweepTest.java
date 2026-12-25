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
import dev.essence.api.v2.events.TeleportRequestResponseEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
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

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
    private final List<PermissionAttachment> attachments = new ArrayList<>();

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
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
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
        this.attachments.add(invited.addAttachment(this.ess, "essence.tpaccept", true));
        this.attachments.add(requester.addAttachment(this.ess, "essence.tpa", true));

        final Commandtpa tpa = new Commandtpa();
        tpa.setEssence(this.ess);
        tpa.run(this.server, requesterUser, "tpa", new String[] {invited.getName()});
        assertTrue(invitedUser.hasPendingTpaRequests(false, false),
                "the request was never queued on the invited player, so this case cannot show the sweep loop");

        this.cancels.reset();
        final Commandtpdeny deny = new Commandtpdeny();
        deny.setEssence(this.ess);
        deny.run(this.server, invitedUser, "tpdeny", new String[] {"*"});

        assertEquals(1, this.cancels.count(),
                "/tpdeny * asked the same pending request more than once after a plugin cancelled the answer: the"
                        + " cancelled request stays pending, so the sweep picks it again and spins on it instead of"
                        + " ending");
        assertTrue(invitedUser.hasPendingTpaRequests(false, false),
                "a cancelled answer must leave the request pending for the player to answer again");
    }

    private PlayerMock online(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(this.world, 12.5, 64.0, 12.5));
        this.created.add(player);
        return player;
    }

    /** Refuses the answers a plugin refuses; the budget keeps a spinning sweep from running away. */
    private static final class CancellingResponses implements Listener {
        private static final int BUDGET = 2;
        private final AtomicInteger seen = new AtomicInteger();

        @EventHandler
        public void onResponse(final TeleportRequestResponseEvent event) {
            if (this.seen.incrementAndGet() <= BUDGET) {
                event.setCancelled(true);
            }
        }

        private void reset() {
            this.seen.set(0);
        }

        private int count() {
            return this.seen.get();
        }
    }
}
