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
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scheduler.BukkitWorker;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.fail;

/** Helpers for the asynchronous work a MockBukkit class has to wait for: teardown, and the state a save produces. */
public final class TestTeardown {

    private static final long SETTLE_TIMEOUT_MS = 10000L;
    private static final long SETTLE_POLL_MS = 10L;
    private static final int IDLE_CHECKS_REQUIRED = 2;
    /**
     * How long the scheduler has to stay quiet before a class counts as settled.
     *
     * <p>{@code runTaskAsynchronously} hands a one-shot task straight to MockBukkit's pool - the task never enters
     * the scheduled list {@code getNumberOfQueuedAsyncTasks()} walks - and it appears in {@code getActiveWorkers()}
     * only once its thread has started. A save submitted in a test's last moments is therefore in neither counter for
     * a few milliseconds, and two samples taken an instant apart can both read zero while that save is on its way to
     * a thread: main reddened that way on {@code TeleportWarmupCancelTest} at 75723ab, judged "0 queued, 1 running"
     * in the same breath. The window is what makes "0 and 0" mean the pool was quiet rather than merely unobserved;
     * at 5 sleeps of 10 ms it costs the suite ~30 ms per case and still fails a real leak at the full budget.</p>
     */
    private static final long QUIET_WINDOW_MS = 50L;
    /** How long {@link #awaitState} waits before it names what never arrived. */
    private static final long AWAIT_TIMEOUT_MS = 10000L;
    /** How long one wait slice is, so the wait rechecks the state instead of sleeping through the bound. */
    private static final long AWAIT_POLL_MS = 20L;
    /** How long one static queue's barrier waits before it fails, so a stuck writer reddens instead of hanging CI. */
    private static final long QUEUE_DRAIN_TIMEOUT_MS = 10000L;

    private TestTeardown() {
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
     * <p>A pool that is still busy when the wait runs out fails here, naming what is left. A task that outlives its
     * own class is still running when the next class tears down, and MockBukkit's {@code unmock()} throws the task's
     * exception in that class instead - main reddened on {@code ConfigBrowserMenuTest} that way, with a
     * {@code ConcurrentModificationException} from a class that starts no async work and no stack for the leak. The
     * class that left the work behind is the class that has to fail for it.</p>
     *
     * <p>The scheduler is only one of the queues a class can leave work on: {@link #awaitStaticQueues} runs before
     * this wait with a bounded barrier on every executor the plugin keeps statically, because a task already inside
     * one of those is invisible to the counters below - and outlives the class that queued it. It runs first so that
     * whatever it flushes into the scheduler is then waited for here, rather than judged in the instant the drain
     * began.</p>
     *
     * @param server the mock server whose scheduler holds the work
     */
    public static void settleAsyncWork(final ServerMock server) {
        // The static queues are drained before the wait, not after it. A drain can itself start scheduler work - the
        // write queue flushing a save hands the snapshot on - and draining afterwards judged a class settled at the
        // instant the drain began and then re-read the counters and failed it for work that drain had just started.
        awaitStaticQueues();
        final long deadline = System.currentTimeMillis() + SETTLE_TIMEOUT_MS;
        long quietSince = -1L;
        while (System.currentTimeMillis() < deadline) {
            if (server.getScheduler().getNumberOfQueuedAsyncTasks() == 0
                    && runningWorkers(server) == 0) {
                if (quietSince < 0L) {
                    quietSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - quietSince >= QUIET_WINDOW_MS) {
                    return;
                }
            } else {
                quietSince = -1L;
            }
            try {
                Thread.sleep(SETTLE_POLL_MS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        final int queued = server.getScheduler().getNumberOfQueuedAsyncTasks();
        final int running = runningWorkers(server);
        if (queued != 0 || running != 0) {
            fail("left " + queued + " async tasks queued and " + running + " running after " + SETTLE_TIMEOUT_MS
                    + " ms: this class is the one that leaked them, and a task left running here throws from the next"
                    + " class's unmock instead, which blames a class that did nothing wrong");
        }
    }

    /**
     * Waits, bounded, for every static queue the plugin hands work to, and fails when one of them does not drain.
     *
     * <p>These are second queues, not the same one: {@link #settleAsyncWork} watches the mock server's scheduler, while
     * the plugin keeps its own executors in static fields - one thread for the whole test JVM each. A task already
     * inside one of them is invisible to the scheduler counters (it is not queued there and it is not a worker there),
     * so a class can settle, unmock, and still be marshalling while the next class tears down, and the exception lands
     * in the class that never asked for it. Each barrier is a no-op submitted behind everything queued before it, and
     * each is bounded: a queue that does not drain fails the class that was settling rather than hanging CI.</p>
     *
     * <p>What it does not cover: a task a queued task submits after the barrier was placed (the barrier drains only
     * what is queued before it), and an executor a class builds for itself rather than the static ones -
     * {@code ModernUUIDCache}'s per-instance scheduled executor is that shape, and cannot be barred from here.</p>
     */
    private static void awaitStaticQueues() {
        awaitStaticExecutor("dev.essence.core.config.EssenceConfiguration", "EXECUTOR_SERVICE",
                "the configuration write queue");
        awaitStaticExecutor("dev.essence.core.I18n", "BUNDLE_LOADER_EXECUTOR", "the message bundle loader");
        awaitStaticExecutor("dev.essence.core.utils.PasteUtil", "PASTE_EXECUTOR_SERVICE", "the paste queue");
    }

    /**
     * Submits a no-op behind everything queued on one static executor and waits, bounded, for it to run.
     *
     * <p>The executor is read by reflection because these are private statics whose only public surface is the submit
     * method itself; a queue that is null or shut down is skipped, since nothing can be queued behind us there.</p>
     *
     * @param owner the class that holds the executor
     * @param field the field holding it
     * @param what  what the queue is, for the failure to name
     */
    private static void awaitStaticExecutor(final String owner, final String field, final String what) {
        final ExecutorService executor;
        try {
            final Field queue = Class.forName(owner).getDeclaredField(field);
            queue.setAccessible(true);
            executor = (ExecutorService) queue.get(null);
        } catch (final ReflectiveOperationException | ClassCastException unreadable) {
            fail("the " + what + " could not be read at " + owner + "." + field + ", so this class cannot be shown to"
                    + " have settled it: " + unreadable);
            return;
        }
        if (executor == null || executor.isShutdown()) {
            return;
        }
        final Future<?> barrier;
        try {
            barrier = executor.submit(() -> {
            });
        } catch (final RejectedExecutionException shutDown) {
            return;
        }
        try {
            barrier.get(QUEUE_DRAIN_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (final TimeoutException stuck) {
            barrier.cancel(false);
            fail(what + " was still working " + QUEUE_DRAIN_TIMEOUT_MS + " ms after this class's async work settled:"
                    + " a task queued here runs on a static executor shared by the whole test JVM, so it outlives this"
                    + " class and throws from the next class's unmock, which blames a class that did nothing wrong."
                    + " Still writing: " + writingThreads());
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail("interrupted while waiting for " + what + " to drain");
        } catch (final ExecutionException failed) {
            fail(what + " reported " + failed.getCause() + " while this class was settling");
        }
    }

    /** The threads a timed-out barrier left inside essence, named so the leak is not anonymous. */
    private static String writingThreads() {
        final StringBuilder named = new StringBuilder();
        for (final Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            final StackTraceElement[] stack = entry.getValue();
            boolean ours = false;
            for (final StackTraceElement frame : stack) {
                if (frame.getClassName().startsWith("dev.essence.")) {
                    ours = true;
                    break;
                }
            }
            if (!ours) {
                continue;
            }
            named.append('[').append(entry.getKey().getName());
            for (final StackTraceElement frame : stack) {
                named.append(" at ").append(frame);
            }
            named.append(']');
        }
        return named.length() == 0 ? "no essence thread was live, so the work is stuck in the executor's own queue"
                : named.toString();
    }

    /**
     * Waits, bounded, for the state a write produces, and fails naming what it waited for.
     *
     * <p>A save does not write: {@link EssenceConfiguration#save()} hands a snapshot to the write queue, and a save
     * from a thread other than the primary one only schedules that snapshot for a tick the test thread never gives it
     * unless it ticks by hand. {@code flushPendingWrites()} drains what is already queued, so it says nothing about a
     * save that was scheduled and not run, or one that was still being made on the async pool. Three things therefore
     * happen on every pass: the queue is drained, the scheduler is ticked so a queued snapshot runs, and the async
     * pool is watched for going idle - which is what a join flow's own save needs before it exists at all.
     *
     * <p>The wait either finds the state or fails with the description and the pool's own counters. It never returns
     * quietly on its deadline: a wait that cannot fail is a sleep in a helper's name, and the assertion that follows
     * it then blames the code under test for a save the test never waited for.
     *
     * @param server the mock server whose scheduler holds the work
     * @param what   what the caller is waiting for, named with the path or value it can check by hand
     * @param state  the state to wait for, re-read on every pass
     */
    public static void awaitState(final ServerMock server, final String what, final BooleanSupplier state) {
        final long deadline = System.currentTimeMillis() + AWAIT_TIMEOUT_MS;
        int idleChecks = 0;
        while (System.currentTimeMillis() < deadline) {
            EssenceConfiguration.flushPendingWrites();
            server.getScheduler().performTicks(1L);
            if (server.getScheduler().getNumberOfQueuedAsyncTasks() == 0
                    && runningWorkers(server) == 0) {
                idleChecks++;
            } else {
                idleChecks = 0;
            }
            if (idleChecks >= IDLE_CHECKS_REQUIRED && state.getAsBoolean()) {
                // The tick above can queue a snapshot of its own; drain it so the caller reads the bytes it seeded.
                EssenceConfiguration.flushPendingWrites();
                return;
            }
            try {
                Thread.sleep(AWAIT_POLL_MS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for " + what);
            }
        }
        fail("waited " + AWAIT_TIMEOUT_MS + " ms for " + what + " and it never arrived: the scheduler holds "
                + server.getScheduler().getNumberOfQueuedAsyncTasks() + " queued async tasks and "
                + runningWorkers(server) + " running, so the save was not still in flight");
    }

    /**
     * Waits, bounded, for the write path to have nothing left to run: the queue is drained, no snapshot is scheduled,
     * and the async pool is idle. A case waits for this before it mutates a record the join flow is still saving.
     *
     * @param server the mock server whose scheduler holds the work
     * @param what   what the caller is waiting for, such as the record's file
     */
    public static void awaitSettled(final ServerMock server, final String what) {
        awaitState(server, what, () -> true);
    }

    /**
     * Waits, bounded, for a file a save was supposed to produce.
     *
     * @param server the mock server whose scheduler holds the work
     * @param file   the file to wait for
     * @param what   what the file is, for the failure to name
     */
    public static void awaitFile(final ServerMock server, final File file, final String what) {
        awaitState(server, what + " at " + file, () -> file.isFile());
    }
}
