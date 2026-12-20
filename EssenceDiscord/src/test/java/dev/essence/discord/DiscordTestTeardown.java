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
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scheduler.BukkitWorker;
import org.mockbukkit.mockbukkit.ServerMock;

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

    /**
     * Whether a worker the scheduler still lists is actually running.
     *
     * <p>MockBukkit removes a worker from {@code getActiveWorkers()} only when {@code ScheduledTask.run()} returns
     * normally. A repeating async task is submitted once per tick, and a submission still queued when the class
     * cancels the task throws {@code CancellationException} out of {@code ScheduledTask.run()} instead of running, so
     * the entry is never removed: the counters then report a worker with no thread running it, and a class that
     * leaked nothing fails here. A cancelled task whose thread is no longer inside {@code ScheduledTask.run} is
     * finished; an uncancelled one, and a cancelled one still spinning, are the shapes a real leak has and stay
     * counted.</p>
     *
     * @param worker a worker the scheduler still lists
     * @return whether the worker is running something
     */
    private static boolean stillRunning(final BukkitWorker worker) {
        if (!(worker instanceof BukkitTask) || !((BukkitTask) worker).isCancelled()) {
            return true;
        }
        final Thread thread = worker.getThread();
        if (thread == null) {
            return false;
        }
        for (final StackTraceElement frame : thread.getStackTrace()) {
            if ("run".equals(frame.getMethodName()) && frame.getClassName().endsWith("ScheduledTask")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Counts the workers the scheduler lists that are still running, ignoring the cancelled entries it never removes.
     *
     * @param server the mock server whose scheduler holds the work
     * @return how many listed workers are running
     */
    private static int runningWorkers(final ServerMock server) {
        int running = 0;
        for (final BukkitWorker worker : server.getScheduler().getActiveWorkers()) {
            if (stillRunning(worker)) {
                running++;
            }
        }
        return running;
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
                    && runningWorkers(server) == 0) {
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
        final int running = runningWorkers(server);
        if (queued != 0 || running != 0) {
            fail("left " + queued + " async tasks queued and " + running + " running after " + SETTLE_TIMEOUT_MS
                    + " ms: this class is the one that leaked them, and a task left running here throws from the next"
                    + " class's unmock instead, which blames a class that did nothing wrong");
        }
    }
}
