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
package dev.essence.core;

import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.World;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The teleport cooldown is stamped before the move and, until now, was never refunded when the move did not happen: a
 * teleport a listener refused still spent the player's cooldown, so the next real teleport was refused for a move the
 * player never made. The stamp must survive only a teleport that happened; a refused one leaves the timestamp where it
 * was.
 */
public class TeleportCooldownRefundTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        world = server.addSimpleWorld("cooldownWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static PlayerMock newPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
        return player;
    }

    @Test
    public void aTeleportAListenerRefusedDoesNotSpendTheCooldown() throws Exception {
        final PlayerMock player = newPlayer("cooldownRefused");
        final User user = ess.getUser(player);
        assertEquals(0L, user.getLastTeleportTimestamp(), "a fresh player has no cooldown stamp");

        final Listener veto = new Listener() {
            @EventHandler(priority = EventPriority.HIGHEST)
            public void refuse(final PreTeleportEvent event) {
                event.setCancelled(true);
            }
        };
        server.getPluginManager().registerEvents(veto, ess);
        try {
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            user.getAsyncTeleport().now(player.getLocation().clone(), true, PlayerTeleportEvent.TeleportCause.PLUGIN, future);

            assertFalse(future.get(10, TimeUnit.SECONDS), "the listened-for PreTeleportEvent must refuse the move");
            assertEquals(0L, user.getLastTeleportTimestamp(),
                    "a teleport a listener refused still spent the player's cooldown, so the next real teleport is "
                            + "refused for a move the player never made");
        } finally {
            org.bukkit.event.HandlerList.unregisterAll(veto);
        }
    }

    /**
     * The control: the stamp is taken when the cooldown is charged, and a teleport whose future reports success keeps
     * it. Driven through {@code cooldown(false, future)} rather than a live move, because the move itself needs a
     * world provider MockBukkit does not stand up.
     */
    @Test
    public void aTeleportThatHappensKeepsTheCooldownStamp() throws Exception {
        final PlayerMock player = newPlayer("cooldownHappens");
        final User user = ess.getUser(player);

        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        user.getAsyncTeleport().cooldown(false, future);
        assertTrue(user.getLastTeleportTimestamp() > 0L, "a real teleport stamps the cooldown");

        future.complete(Boolean.TRUE);
        assertTrue(user.getLastTeleportTimestamp() > 0L, "a teleport that happened keeps the cooldown");
    }
}
