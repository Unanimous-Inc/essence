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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins who fails when a class leaves an async task behind: the class that leaked it, not whichever class happens to
 * settle next.
 *
 * <p>A task that outlives its own {@link TestTeardown#settleAsyncWork} call is still running when the next class
 * tears down, so MockBukkit's {@code unmock()} throws the task's exception there and the red names a class that did
 * nothing wrong - and carries no stack for the leak. The settle therefore fails on the pool state it finds, and these
 * two cases hold it to that: one leaves a task blocked on a gate and expects the failure, one leaves nothing behind
 * and expects none.</p>
 */
class TestTeardownAsyncLeakTest {

    private ServerMock server;
    private PluginMock plugin;
    private CountDownLatch gate;

    @BeforeEach
    void setUp() {
        this.gate = new CountDownLatch(1);
        this.server = MockBukkit.mock();
        this.plugin = MockBukkit.createMockPlugin();
    }

    @AfterEach
    void tearDown() {
        this.gate.countDown();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @Test
    @DisplayName("a task a class leaves running fails that class's own settle")
    void settleAsyncWorkFailsTheClassThatLeftATaskRunning() {
        this.server.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            try {
                this.gate.await(60L, TimeUnit.SECONDS);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        });
        this.awaitWorker();
        final AssertionError leak = assertThrows(AssertionError.class,
                () -> TestTeardown.settleAsyncWork(this.server),
                "the class that leaked an async task was reported green: the settle returned with the task still"
                        + " running, so the red lands on whichever class settles next");
        assertTrue(leak.getMessage() != null && leak.getMessage().contains("async"),
                "the failure must name the async work it found: " + leak.getMessage());
    }

    @Test
    @DisplayName("a pool with nothing left running settles without a failure")
    void settleAsyncWorkPassesWhenNothingIsLeftRunning() {
        this.server.getScheduler().runTaskAsynchronously(this.plugin, () -> { });
        TestTeardown.settleAsyncWork(this.server);
        assertTrue(this.server.getScheduler().getActiveWorkers().isEmpty(), "the settle must return an idle pool");
        assertTrue(this.server.getScheduler().getNumberOfQueuedAsyncTasks() == 0, "the settle must return a drained"
                + " queue");
    }

    /** Waits, bounded, for the leaked task to be running on the pool, so the settle below cannot miss it. */
    private void awaitWorker() {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            if (!this.server.getScheduler().getActiveWorkers().isEmpty()) {
                return;
            }
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the leaked task to start");
            }
        }
        fail("the leaked task never reached the pool, so the case proves nothing: the scheduler reports "
                + this.server.getScheduler().getNumberOfQueuedAsyncTasks() + " queued async tasks and "
                + this.server.getScheduler().getActiveWorkers().size() + " running");
    }
}
