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

import dev.essence.legacy.provider.WorldInfoProvider;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the named random location lookup completes when the chunk load underneath it failed.
 *
 * <p>{@code RandomTeleport#getRandomLocation(String)} ended with {@code attemptRandomLocation(...).thenAccept(
 * future::complete)}: when the calculation fails, that {@code thenAccept} is skipped and the lookup future the
 * command holds never resolves. {@code /tpr <location>} and the other-player form both use this named lookup.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class RandomTeleportNamedLookupChunkFailureTest {

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.ess.getRandomTeleport().reloadConfig();
        final Field field = RandomTeleport.class.getDeclaredField("worldInfoProvider");
        field.setAccessible(true);
        field.set(this.ess.getRandomTeleport(), new FixedHeightProvider());
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aFailedChunkLoadCompletesTheNamedLookupExceptionally() throws Exception {
        final World world = new FailingChunkWorld("tprNamedFailureWorld");
        this.server.addWorld((WorldMock) world);
        final RandomTeleport randomTeleport = this.ess.getRandomTeleport();
        randomTeleport.setCenter("wild", new Location(world, 0.5, 64.0, 0.5));

        final CompletableFuture<Location> lookup = randomTeleport.getRandomLocation("wild");

        final long deadline = System.currentTimeMillis() + 2000L;
        while (!lookup.isDone() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10L);
        }
        assertTrue(lookup.isCompletedExceptionally(),
                "a chunk load that failed left the named random location lookup unresolved, so /tpr <location> and "
                        + "the other-player form can never be told the teleport did not happen: isDone=" + lookup.isDone()
                        + ", isCancelled=" + lookup.isCancelled());
    }

    /** The height lookup the provider registry does not resolve under MockBukkit. */
    private static final class FixedHeightProvider implements WorldInfoProvider {
        @Override
        public int getMaxHeight(final World world) {
            return 256;
        }

        @Override
        public int getLogicalHeight(final World world) {
            return 256;
        }

        @Override
        public int getMinHeight(final World world) {
            return -64;
        }
    }

    /** A real mock world whose chunk load fails, so the failure path is the one the lookup takes. */
    private static final class FailingChunkWorld extends WorldMock {
        FailingChunkWorld(final String name) {
            super(WorldCreator.name(name));
        }

        @Override
        public CompletableFuture<Chunk> getChunkAtAsync(final int x, final int z, final boolean shouldGenerate, final boolean urgent) {
            final CompletableFuture<Chunk> failed = new CompletableFuture<>();
            failed.completeExceptionally(new IllegalStateException("chunk load refused"));
            return failed;
        }
    }
}
