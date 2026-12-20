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
package dev.essence.core.harness;

import dev.essence.core.TestTeardown;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins that {@link AsyncLeakGuard} fails a leaking class under its own name without that class opting in.
 *
 * <p>Each case runs its fixture through a launcher of its own, because the point of the guard is what happens to a
 * class the ordinary run reports on: a fixture that leaks here must come back FAILED from the engine, naming itself
 * and the work it left. Doing it this way also keeps a deliberately leaking fixture out of the suite's own results.
 *
 * <p>The fixtures carry {@link Disabled}, so Gradle's own scan - which reads a nested class with test methods as a
 * test class in its own right - does not run them beside these cases; the launcher below deactivates the disabled
 * condition, so a fixture still runs when a case selects it. Without that, the fixtures and the cases ran at once and
 * an "Already mocking" from one fixture read as a broken guard in another.
 *
 * <p>The leaking fixtures never unmock: that is what a class that forgets leaves behind, and it is the state the
 * guard has to see. The case releases their task and unmocks from a {@code finally}, so the mock never reaches the
 * next case even when the assertion in the middle fails.</p>
 */
class AsyncLeakGuardTest {

    @Test
    @DisplayName("a class that leaves an async task behind fails through the guard, naming itself and the work left")
    void guardFailsTheClassThatLeaked() {
        LeaksOneAsyncTask.rearm();
        try {
            final TestExecutionSummary summary = this.run(LeaksOneAsyncTask.class);
            assertEquals(1, summary.getTestsFailedCount(), this.describe(summary,
                    "the leaking fixture was reported green: nothing asked it to settle its work, so its task is free"
                            + " to throw from whichever class tears down next"));
            assertEquals(1, summary.getTestsStartedCount(),
                    "the fixture never ran a case, so its result proves nothing");
            final String message = failureMessage(summary);
            assertTrue(message.contains(LeaksOneAsyncTask.class.getName()),
                    "the failure has to name the class that left the task behind: " + message);
            assertTrue(message.contains("async"),
                    "the failure has to name the work it found: " + message);
        } finally {
            LeaksOneAsyncTask.release();
            this.unmockWhateverTheRunLeft();
        }
    }

    @Test
    @DisplayName("a class that settles its own work passes, and the guard was standing there while it did")
    void guardLetsCleanWorkPass() {
        try {
            final TestExecutionSummary summary = this.run(SettlesItsOwnWork.class);
            assertEquals(0, summary.getTestsFailedCount(), this.describe(summary,
                    "a fixture that settles its own async work was failed by the guard"));
            assertEquals(1, summary.getTestsSucceededCount(),
                    "the clean fixture never ran a case to completion, so its green proves nothing");
            assertTrue(AsyncLeakGuard.inspected(SettlesItsOwnWork.class),
                    "the guard never inspected the clean fixture: the pass came from autodetection not reaching it,"
                            + " not from it finding nothing to settle");
        } finally {
            this.unmockWhateverTheRunLeft();
        }
    }

    @Test
    @DisplayName("a class that opts into nothing is covered: no hook, no helper, and its leak still fails it")
    void guardReachesAClassThatOptsIntoNothing() {
        try {
            final List<String> hooks = this.lifecycleHooksOf(OptsIntoNothing.class);
            OptsIntoNothing.rearm();
            assertTrue(hooks.isEmpty(), hooks.isEmpty() ? ""
                    : "the fixture opts into the lifecycle, so it cannot show the guard reaches a class that does"
                    + " not: " + hooks);
            final TestExecutionSummary summary = this.run(OptsIntoNothing.class);
            assertEquals(1, summary.getTestsFailedCount(), this.describe(summary,
                    "a fixture with no lifecycle hook and no call to the helper was reported green, so the guard"
                            + " still only protects the classes that opt in"));
            final String message = failureMessage(summary);
            assertTrue(message.contains(OptsIntoNothing.class.getName()),
                    "the failure has to name the class that opted into nothing: " + message);
        } finally {
            OptsIntoNothing.release();
            this.unmockWhateverTheRunLeft();
        }
    }

    /**
     * Unmocks whatever a fixture left standing, from a {@code finally} so a failed assertion cannot carry the mock
     * into the next case - an "Already mocking" there would read as a broken guard.
     */
    private void unmockWhateverTheRunLeft() {
        if (MockBukkit.isMocked()) {
            final ServerMock left = MockBukkit.getMock();
            TestTeardown.settleAsyncWork(left);
            MockBukkit.unmock();
        }
    }

    /**
     * Runs one fixture through an engine of its own, so the result is the report the suite would have produced.
     *
     * @param fixture the class to discover and run
     * @return what that run reports
     */
    private TestExecutionSummary run(final Class<?> fixture) {
        final LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClass(fixture))
                .configurationParameter("junit.jupiter.conditions.deactivate", "org.junit.*DisabledCondition")
                .build();
        final Launcher launcher = LauncherFactory.create();
        final SummaryGeneratingListener listener = new SummaryGeneratingListener();
        launcher.execute(request, listener);
        return listener.getSummary();
    }

    /** The sentence a run failed with, or the empty string when it failed without one. */
    private static String failureMessage(final TestExecutionSummary summary) {
        final TestExecutionSummary.Failure failure = summary.getFailures().get(0);
        return failure.getException() == null ? "" : String.valueOf(failure.getException().getMessage());
    }

    /** Names what a run reported, built from counts so a passing run never reads an element it does not have. */
    private String describe(final TestExecutionSummary summary, final String what) {
        return what + ": " + summary.getTestsSucceededCount() + " passed, " + summary.getTestsFailedCount()
                + " failed, " + summary.getTestsSkippedCount() + " skipped";
    }

    /** The lifecycle hooks a class declares, so a case can prove the class really opts into nothing. */
    private List<String> lifecycleHooksOf(final Class<?> type) {
        final List<String> hooks = new ArrayList<>();
        for (final Method method : type.getDeclaredMethods()) {
            if (method.isAnnotationPresent(BeforeAll.class) || method.isAnnotationPresent(AfterAll.class)
                    || method.isAnnotationPresent(AfterEach.class) || method.isAnnotationPresent(BeforeEach.class)) {
                hooks.add(method.getName());
            }
        }
        return hooks;
    }

    /** Waits, bounded, for a queued task to be running, so the guard cannot miss it by reading an idle pool. */
    private static void awaitWorker(final ServerMock server) {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            if (!server.getScheduler().getActiveWorkers().isEmpty()) {
                return;
            }
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the queued task to start");
            }
        }
        fail("the queued task never reached the pool, so this case proves nothing: the scheduler reports "
                + server.getScheduler().getNumberOfQueuedAsyncTasks() + " queued async tasks and "
                + server.getScheduler().getActiveWorkers().size() + " running");
    }

    /** A class in the shape a real one leaks in: it mocks a server, queues an async task, and settles nothing. */
    @Disabled("run by AsyncLeakGuardTest, which deactivates the disabled condition")
    static final class LeaksOneAsyncTask {

        private static volatile CountDownLatch gate = new CountDownLatch(1);
        private static ServerMock server;
        private static PluginMock plugin;

        /** Gives the fixture a closed gate again, so a case that runs after another still leaks a running task. */
        static void rearm() {
            gate = new CountDownLatch(1);
        }

        /** Lets the leaked task finish, so the mock can be unmocked after the case has read the failure. */
        static void release() {
            gate.countDown();
        }

        @BeforeAll
        static void mockServer() {
            server = MockBukkit.mock();
            plugin = MockBukkit.createMockPlugin();
        }

        @Test
        void leavesTheTaskRunning() {
            server.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    gate.await(60L, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            awaitWorker(server);
        }
    }

    /** A class that settles its own work, and keeps a live mock at the guard's after-test point. */
    @Disabled("run by AsyncLeakGuardTest, which deactivates the disabled condition")
    static final class SettlesItsOwnWork {

        private static ServerMock server;
        private static PluginMock plugin;

        @BeforeAll
        static void mockServer() {
            server = MockBukkit.mock();
            plugin = MockBukkit.createMockPlugin();
        }

        @AfterEach
        void settle() {
            TestTeardown.settleAsyncWork(server);
        }

        @AfterAll
        static void unmockServer() {
            MockBukkit.unmock();
        }

        @Test
        void queuesWorkAndWaitsForIt() {
            server.getScheduler().runTaskAsynchronously(plugin, () -> { });
        }
    }

    /** A class with no lifecycle hook at all: nothing here opts into anything, and it still leaks a task. */
    @Disabled("run by AsyncLeakGuardTest, which deactivates the disabled condition")
    static final class OptsIntoNothing {

        private static volatile CountDownLatch gate = new CountDownLatch(1);

        /** Gives the fixture a closed gate again, so a case that runs after another still leaks a running task. */
        static void rearm() {
            gate = new CountDownLatch(1);
        }

        /** Lets the leaked task finish, so the mock can be unmocked after the case has read the failure. */
        static void release() {
            gate.countDown();
        }

        @Test
        void leavesTheTaskRunning() {
            final ServerMock server = MockBukkit.mock();
            final PluginMock plugin = MockBukkit.createMockPlugin();
            server.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    gate.await(60L, TimeUnit.SECONDS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
            awaitWorker(server);
        }
    }
}
