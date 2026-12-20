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
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import dev.essence.legacy.api.events.teleport.TeleportWarmupEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /tpaccept} does when the teleport it starts is refused.
 *
 * <p>{@code Commandtpaccept#handleTeleport} starts the teleport and then spends the request - {@code
 * user.removeTpaRequest(request.getName())} sits at the end of the method, not in the success branch. The future it
 * hands the teleport is {@code getNewExceptionFuture}, which reports failures only, so a refusal (a cancelled
 * {@code TeleportWarmupEvent}, which {@code AsyncTeleport} answers with {@code false}) reaches nobody. Both players
 * have been told the accept worked, the request is gone, and nobody moved. The success arm is unexercised: a
 * {@code PlayerTarget} teleport does not complete in this suite, so what happens when the move succeeds is read, not run.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpacceptRefusedTeleportTest {

    private Essence ess;
    private ServerMock server;
    private WorldMock world;
    private Commandtpaccept command;
    private CancelTeleports canceller;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("tpaWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandtpaccept();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void clearRequests() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        if (this.canceller != null) {
            HandlerList.unregisterAll(this.canceller);
            this.canceller = null;
        }
    }

    @Test
    public void aRefusedAcceptKeepsTheRequestAndTellsTheRequester() {
        final User target = this.user("tpaTarget", 10.5, 64.0, 20.5);
        final User requester = this.user("tpaRequester", -30.5, 70.0, 5.5);

        target.requestTeleport(requester, false);
        assertTrue(target.hasPendingTpaRequests(false, false),
                "the harness could not leave a pending request, so this case cannot show what an accept does to one");

        this.canceller = new CancelTeleports();
        this.server.getPluginManager().registerEvents(this.canceller, this.ess);
        this.accept(target);
        this.settle();

        final String heard = this.messages(requester);
        assertTrue(heard.contains("accepted your teleport request"),
                "the harness never reached the teleport at all - the requester was not even told their request was"
                        + " accepted - so this case cannot be read as one about a refused teleport. Told: [" + heard
                        + "]");
        assertTrue(heard.contains("did not happen"),
                "the accept started a teleport that was refused and the requester was told nothing: Commandtpaccept"
                        + " hands the teleport a future that reports failures only, so a refused move never reaches"
                        + " them, and their screen still says the request was accepted. The requester was told: ["
                        + heard + "]");
        assertTrue(target.hasPendingTpaRequests(false, false),
                "the request was spent on a teleport that never happened: Commandtpaccept#handleTeleport removes it at"
                        + " the end of the method rather than when the move succeeds, so the acceptor has to be asked"
                        + " again for a teleport the server refused");
    }

    private User user(final String name, final double x, final double y, final double z) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = new Location(this.world, x, y, z);
        this.world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        player.addAttachment(this.ess, "essence.tpa", true);
        player.addAttachment(this.ess, "essence.tpaccept", true);
        return this.ess.getUser(player);
    }

    /**
     * Gives an accepted teleport the time it needs to land: the move is handed to the chunk load and the scheduler, so
     * a case that reads the location straight after the command reads it before anything has happened.
     */
    private void settle() {
        for (int tick = 0; tick < 60; tick++) {
            this.server.getScheduler().performTicks(1);
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private void accept(final User target) {
        try {
            this.command.run(this.server, target, "tpaccept", new String[0]);
        } catch (final NoChargeException ignored) {
            // The accept defers its charge to the teleport, which is what the assertions read.
        } catch (final Exception ex) {
            throw new AssertionError("the accept failed before it started a teleport: " + ex, ex);
        }
    }

    private String messages(final User user) {
        final StringBuilder said = new StringBuilder();
        String next = ((PlayerMock) user.getBase()).nextMessage();
        while (next != null) {
            said.append(org.bukkit.ChatColor.stripColor(next)).append('\n');
            next = ((PlayerMock) user.getBase()).nextMessage();
        }
        return said.toString();
    }

    /**
     * Refuses the teleport the way another plugin would: the warmup event is cancellable and its refusal answers the
     * future with false, which is the refusal this case is about.
     */
    private static final class CancelTeleports implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onWarmup(final TeleportWarmupEvent event) {
            event.setCancelled(true);
        }
    }
}
