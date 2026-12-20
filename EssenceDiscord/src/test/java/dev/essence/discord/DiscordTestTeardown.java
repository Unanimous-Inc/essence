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
package dev.essence.discord;

import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.scheduler.BukkitWorker;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Waits for the asynchronous work an EssenceDiscord test handed to a background thread, so the class does not unmock while
 * it is still running.
 *
 * <p>EssenceDiscord tests build a real server and load both plugins, and a join, a role sync or a chat relay hands work to
 * the scheduler's async pool. {@code MockBukkit.unmock()} disables the plugins - shutting the configuration write
 * queue down under a save still in flight - before it waits for async tasks, so a task that outlives its own class
 * fails the class that tears down next rather than the one that leaked it. This is the addon's own copy of core's
 * {@code dev.essence.core.TestTeardown#settleAsyncWork}: the core helper sits in core's test source set, which the
 * addon test source sets cannot see without a build change, and one small class is the smaller cost.</p>
 *
 * <p>Polls the pool's own counters instead of calling {@code waitAsyncTasksFinished()}: that method also ticks the
 * live plugin's pending synchronous tasks, and a queued task that re-queues itself every tick keeps it from
 * returning.</p>
 */
public final class DiscordTestTeardown {

    private static final long SETTLE_TIMEOUT_MS = 10000L;
    private static final long SETTLE_POLL_MS = 10L;
    private static final int IDLE_CHECKS_REQUIRED = 2;

    private DiscordTestTeardown() {
    }

    /** Names every worker the scheduler still counts, by task id and thread, so a leak is not anonymous. */
    private static String runningTasks(final ServerMock server) {
        final StringBuilder named = new StringBuilder();
        for (final BukkitWorker worker : server.getScheduler().getActiveWorkers()) {
            named.append("[task ").append(worker.getTaskId()).append(" on ").append(worker.getThread().getName())
                    .append(']');
        }
        return named.length() == 0 ? "no worker was reported" : named.toString();
    }

    /** Dumps the stack of every live thread inside the server, the relay or the plugins, so the stuck frame is named. */
    private static String busyThreads() {
        final StringBuilder named = new StringBuilder();
        for (final Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            boolean ours = false;
            for (final StackTraceElement frame : entry.getValue()) {
                if (frame.getClassName().startsWith("org.mockbukkit.") || frame.getClassName().startsWith("dev.essence.")
                        || frame.getClassName().startsWith("org.apache.logging.")) {
                    ours = true;
                    break;
                }
            }
            if (!ours) {
                continue;
            }
            named.append('[').append(entry.getKey().getName());
            for (final StackTraceElement frame : entry.getValue()) {
                named.append(" at ").append(frame);
            }
            named.append(']');
        }
        return named.length() == 0 ? "no thread was inside the server, the relay or the plugins"
                : named.toString();
    }

    /**
     * A pool that is still busy when the wait runs out fails here, naming what is left, so the class that leaked the work
     * is the class that fails.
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
        final int queued = server.getScheduler().getNumberOfQueuedAsyncTasks();
        final int running = server.getScheduler().getActiveWorkers().size();
        if (queued != 0 || running != 0) {
            fail("left " + queued + " async tasks queued and " + running + " running after " + SETTLE_TIMEOUT_MS
                    + " ms: this class is the one that leaked them, and a task left running here throws from the next"
                    + " class's unmock instead, which blames a class that did nothing wrong. Still running: "
                    + runningTasks(server) + " Threads: " + busyThreads());
        }
    }
}
