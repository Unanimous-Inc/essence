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
package dev.essence.core.utils;

import dev.essence.core.TestTeardown;
import dev.essence.core.IEssence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.mockito.Mockito;

/**
 * Pins the contract {@link PrimaryThread} owes its callers: the task runs on the primary thread, never on the worker
 * that asked for it, and a caller that is already primary gets it inline.
 */
class PrimaryThreadTest {

    private ServerMock server;
    private IEssence ess;

    @BeforeEach
    void setUp() {
        this.server = MockBukkit.mock();
        this.ess = Mockito.mock(IEssence.class);
        Mockito.when(this.ess.getScheduler()).thenReturn(this.server.getScheduler());
        Mockito.when(this.ess.isEnabled()).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @Test
    @DisplayName("a worker's task is queued for the primary thread, not run on the worker")
    void handsAWorkersTaskToThePrimaryThread() throws InterruptedException {
        final AtomicReference<Thread> ranOn = new AtomicReference<>();
        final Thread worker = new Thread(() -> PrimaryThread.run(this.ess, () -> ranOn.set(Thread.currentThread())));
        worker.start();
        worker.join();

        assertNull(ranOn.get(), "the task ran on the worker that asked for it: the seam did not hand it over");
        this.server.getScheduler().performTicks(1L);
        assertSame(Thread.currentThread(), ranOn.get(), "the task was queued but did not run on the primary thread");
    }

    @Test
    @DisplayName("a primary caller gets the task inline, so its ordering and exceptions are unchanged")
    void runsAPrimaryCallersTaskInline() {
        final AtomicReference<Thread> ranOn = new AtomicReference<>();
        PrimaryThread.run(this.ess, () -> ranOn.set(Thread.currentThread()));
        assertSame(Thread.currentThread(), ranOn.get(), "the task did not run before the call returned");
    }

    @Test
    @DisplayName("a disabled plugin still answers the caller who is already primary")
    void answersAPrimaryCallerWhenThePluginIsDisabled() {
        Mockito.when(this.ess.isEnabled()).thenReturn(false);
        final AtomicReference<Thread> ranOn = new AtomicReference<>();
        PrimaryThread.run(this.ess, () -> ranOn.set(Thread.currentThread()));
        assertSame(Thread.currentThread(), ranOn.get(), "the caller was not answered while the plugin was disabled");
    }
}
