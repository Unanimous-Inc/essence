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

import dev.essence.core.config.EssenceConfiguration;
import org.mockbukkit.mockbukkit.ServerMock;

/** Teardown helpers for MockBukkit test classes. */
public final class TestTeardown {

    private static final long SETTLE_TIMEOUT_MS = 10000L;
    private static final long SETTLE_POLL_MS = 10L;
    private static final int IDLE_CHECKS_REQUIRED = 2;

    private TestTeardown() {
    }

    /**
     * Waits for the work a test handed to a background thread, so the class does not unmock while it is still
     * running.
     * <p>
     * A player join hands {@code delayedJoin} to the scheduler's async pool and that thread saves the player's user
     * data, serialising a live configuration node. {@code MockBukkit.unmock()} disables the plugin - shutting the
     * configuration write queue down under that save - before it waits for async tasks, so a save still in flight
     * runs against a disabled plugin and the class fails from {@code MockBukkit.unmock()} rather than from an
     * assertion.
     * <p>
     * Polls the pool's own counters instead of calling {@code waitAsyncTasksFinished()}: that method also ticks the
     * live plugin's pending synchronous tasks, and a queued task that re-queues itself every tick keeps it from
     * returning.
     *
     * @param server the mock server whose scheduler holds the work
     */
    public static void settleAsyncWork(final ServerMock server) {
        final long deadline = System.currentTimeMillis() + SETTLE_TIMEOUT_MS;
        int idleChecks = 0;
        while (System.currentTimeMillis() < deadline && idleChecks < IDLE_CHECKS_REQUIRED) {
            if (server.getScheduler().getNumberOfQueuedAsyncTasks() == 0
                    && server.getScheduler().getActiveWorkers().isEmpty()) {
                idleChecks++;
            } else {
                idleChecks = 0;
            }
            try {
                Thread.sleep(SETTLE_POLL_MS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        EssenceConfiguration.flushPendingWrites();
    }
}
