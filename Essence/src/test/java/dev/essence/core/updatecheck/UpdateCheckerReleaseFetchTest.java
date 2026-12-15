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
package dev.essence.core.updatecheck;

import dev.essence.core.Essence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The release update check hands its result back through the same kind of future that
 * {@code getVersionMessages} {@code join()}s, and {@code fetchLatestRelease} completed that future
 * inside its task and only cleared {@code pendingReleaseFuture} afterwards. A caller woken by the
 * completion re-entered the fetch, read the slot, and could still see the finished future - so a
 * retry after a failed release fetch was handed the dead future and never refetched; a player
 * running {@code /essence version} twice after a failure got the cached error and no answer.
 * {@code fetchLatestDev} was fixed the same way, and these cases pin the release ordering.
 *
 * <p>The release fetch opens a real connection to the GitHub API before it does anything else, so
 * the failure is driven through the checker's own {@code openConnection} instead of the network.
 * The async scheduler is a queue the test drains itself: the retry is registered as the fetch
 * future's completion callback and runs on the task thread inside the completion, which is the
 * window the fix closes, so the ordering is exercised every run rather than whenever a race is
 * lost. Every wait below is bounded and nothing polls.</p>
 */
public class UpdateCheckerReleaseFetchTest {
    private static final long WAIT_SECONDS = 2;

    private final Queue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    private UpdateChecker checker;

    @BeforeEach
    public void setUp() {
        final Essence ess = mock(Essence.class);
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            this.tasks.add(invocation.getArgument(0));
            return null;
        });
        this.checker = spy(new UpdateChecker(ess));
    }

    @Test
    public void failedReleaseFetchStillCompletesTheFuture() throws Exception {
        doThrow(new IOException("connection reset"))
                .when(this.checker).openConnection(anyString());

        final CompletableFuture<UpdateChecker.RemoteVersion> failed = this.checker.fetchLatestRelease();
        runNextTask();

        final UpdateChecker.RemoteVersion result = failed.get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertNotNull(result, "a failed release fetch must still complete the future");
        assertEquals(UpdateChecker.BranchStatus.ERROR, result.getBranchStatus(),
                "the failure must surface as an error, not be swallowed");
    }

    @Test
    public void failedReleaseFetchDoesNotPoisonTheNextCall() throws Exception {
        final HttpURLConnection connection = mock(HttpURLConnection.class);
        when(connection.getResponseCode()).thenReturn(HttpURLConnection.HTTP_OK);
        when(connection.getInputStream()).thenReturn(new ByteArrayInputStream(
                "{\"tag_name\":\"v9.9.9\"}".getBytes(StandardCharsets.UTF_8)));

        doThrow(new IOException("rate limited"))
                .doReturn(connection)
                .when(this.checker).openConnection(anyString());
        doReturn(new UpdateChecker.RemoteVersion(UpdateChecker.BranchStatus.IDENTICAL, 0))
                .when(this.checker).fetchDistance(anyString(), anyString());

        final CompletableFuture<UpdateChecker.RemoteVersion> failed = this.checker.fetchLatestRelease();
        final AtomicReference<CompletableFuture<UpdateChecker.RemoteVersion>> retried = new AtomicReference<>();
        failed.whenComplete((result, throwable) -> retried.set(this.checker.fetchLatestRelease()));

        runNextTask();

        assertEquals(UpdateChecker.BranchStatus.ERROR, failed.get(WAIT_SECONDS, TimeUnit.SECONDS).getBranchStatus());
        assertNotSame(failed, retried.get(), "a failed fetch must not leave the dead future in place");

        runNextTask();
        final UpdateChecker.RemoteVersion result = retried.get().get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertEquals(UpdateChecker.BranchStatus.IDENTICAL, result.getBranchStatus(), "the next call must fetch again");
        verify(this.checker, times(2)).openConnection(anyString());
    }

    private void runNextTask() throws InterruptedException {
        final Runnable task = this.tasks.poll();
        assertNotNull(task, "the fetch must be scheduled asynchronously");
        final Thread worker = new Thread(task);
        worker.start();
        worker.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS));
        assertFalse(worker.isAlive(), "the fetch task must finish within the test's bound");
    }
}
