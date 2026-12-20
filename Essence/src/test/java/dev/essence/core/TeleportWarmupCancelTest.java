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

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what the future a warmup was started with holds when the warmup is cancelled instead of run.
 *
 * <p>{@code AsyncTeleport.teleport} hands the caller's future to {@code AsyncTimedTeleport}, which answers it only
 * from the branch that teleports. Every cancellation - the player moved, took damage, or left the server - stops the
 * timer and never completes that future, so a caller that waits on it waits for a teleport that will never come and
 * never be reported as refused.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TeleportWarmupCancelTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private PlayerMock player;
    private User user;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.world = this.server.addSimpleWorld("warmupWorld");
        this.player = this.server.addPlayer("warmupPlayer");
        this.user = this.ess.getUser(this.player);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetState() {
        Essence.TESTING = true;
        this.player.teleport(new Location(this.world, 0.5, 64.0, 0.5));
    }

    @Test
    public void aWarmupWhosePlayerLeftAnswersTheFutureItWasGiven() {
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        final AsyncTimedTeleport warmup = new AsyncTimedTeleport(this.user, this.ess, this.user.getAsyncTeleport(),
                2000L, future, this.user, new LocationTarget(new Location(this.world, 10.5, 64.0, 10.5)),
                null, TeleportCause.COMMAND, false);

        this.player.disconnect();
        warmup.run();

        assertTrue(future.isDone(),
                "a warmup cancelled because the player left never answered the future it was started with: every "
                        + "caller waiting on it waits for a teleport that will never be attempted, and nothing tells it "
                        + "the teleport was refused");
        assertEquals(Boolean.FALSE, future.getNow(Boolean.TRUE),
                "a warmup cancelled because the player left reported that the teleport happened");
    }
}
