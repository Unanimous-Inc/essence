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

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins that a random location lookup whose chunk load failed completes rather than hanging forever.
 *
 * <p>{@code RandomTeleport#calculateRandomLocation} chains its continuation with {@code thenAccept} only, so a chunk
 * future that completes exceptionally leaves the outer future unresolved, and the caller - {@code /tpr} among them -
 * never hears an outcome it could report. The world here is a mock whose chunk load fails.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class RandomTeleportChunkFailureCompletesLookupTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.ess.getRandomTeleport().reloadConfig();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aFailedChunkLoadCompletesTheLookupExceptionally() throws Exception {
        final World world = mock(World.class);
        when(world.getMaxHeight()).thenReturn(256);
        when(world.getEnvironment()).thenReturn(World.Environment.NORMAL);
        final CompletableFuture<Chunk> failedChunk = new CompletableFuture<>();
        failedChunk.completeExceptionally(new IllegalStateException("chunk load refused"));
        when(world.getChunkAtAsync(anyInt(), anyInt(), anyBoolean())).thenReturn(failedChunk);
        when(world.getChunkAtAsync(anyInt(), anyInt(), anyBoolean(), anyBoolean())).thenReturn(failedChunk);
        when(world.getChunkAtAsync(anyInt(), anyInt())).thenReturn(failedChunk);
        when(world.getChunkAtAsync(any(Location.class))).thenReturn(failedChunk);
        when(world.getChunkAtAsync(any(Location.class), anyBoolean())).thenReturn(failedChunk);

        final CompletableFuture<Location> lookup = this.ess.getRandomTeleport()
                .getRandomLocation(new Location(world, 0.5, 64.0, 0.5), 10.0, 20.0);

        final long deadline = System.currentTimeMillis() + 2000L;
        while (!lookup.isDone() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        assertTrue(lookup.isCompletedExceptionally(),
                "a chunk load that failed left the random location lookup unresolved, so no caller - /tpr among them "
                        + "- can ever be told the teleport did not happen: isDone=" + lookup.isDone()
                        + ", isCancelled=" + lookup.isCancelled());
    }
}
