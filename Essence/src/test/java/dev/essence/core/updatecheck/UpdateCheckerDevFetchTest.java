package dev.essence.core.updatecheck;

import dev.essence.core.Essence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The dev update check hands its result back through a future that {@code getVersionMessages}
 * {@code join()}s on an async thread. {@code fetchLatestDev} used to complete that future only on
 * success, so one empty or malformed GitHub response left it open forever and every later
 * {@code /essence version} and every joining player with {@code essence.updatecheck} blocked a
 * scheduler thread. A plain {@code join()} would hang this suite rather than fail it, so every wait
 * below is bounded.
 *
 * <p>The fetch is stubbed through the checker's own {@code fetchDistance} instead of the network,
 * and the plugin is a Mockito mock whose async scheduler is a real thread, so the dev fetch really
 * does run — and fail — off the test thread. The test calls {@code fetchLatestDev} directly because
 * that is the future {@code getVersionMessages} joins on a dev build; the {@code release} resource
 * that decides the build kind is not what is under test.</p>
 */
public class UpdateCheckerDevFetchTest {
    private static final long WAIT_SECONDS = 2;

    private ExecutorService async;
    private UpdateChecker checker;

    @BeforeEach
    public void setUp() {
        this.async = Executors.newSingleThreadExecutor();
        final Essence ess = mock(Essence.class);
        when(ess.runTaskAsynchronously(any(Runnable.class))).thenAnswer(invocation -> {
            this.async.execute(invocation.getArgument(0));
            return null;
        });
        this.checker = spy(new UpdateChecker(ess));
    }

    @AfterEach
    public void tearDown() {
        this.async.shutdownNow();
    }

    @Test
    public void failedDevFetchStillCompletesTheFuture() throws Exception {
        doThrow(new NullPointerException("empty response body"))
                .when(this.checker).fetchDistance(anyString(), anyString());

        final UpdateChecker.RemoteVersion result = this.checker.fetchLatestDev().get(WAIT_SECONDS, TimeUnit.SECONDS);

        assertNotNull(result, "a failed dev fetch must still complete the future");
        assertEquals(UpdateChecker.BranchStatus.ERROR, result.getBranchStatus(),
                "the failure must surface as an error, not be swallowed");
    }

    @Test
    public void failedDevFetchDoesNotPoisonTheNextCall() throws Exception {
        doThrow(new IllegalStateException("rate limited"))
                .doReturn(new UpdateChecker.RemoteVersion(UpdateChecker.BranchStatus.IDENTICAL, 0))
                .when(this.checker).fetchDistance(anyString(), anyString());

        final CompletableFuture<UpdateChecker.RemoteVersion> failed = this.checker.fetchLatestDev();
        assertEquals(UpdateChecker.BranchStatus.ERROR, failed.get(WAIT_SECONDS, TimeUnit.SECONDS).getBranchStatus());
        // The future completes inside the task's catch block, but pendingDevFuture is only cleared in
        // its finally. Waking on the future can therefore beat the clear, and the next call would see
        // the dead future still pending. The single-thread executor runs FIFO, so a no-op queued behind
        // the fetch only runs once that task, finally included, has returned.
        awaitAsyncIdle();

        final CompletableFuture<UpdateChecker.RemoteVersion> retried = this.checker.fetchLatestDev();
        assertNotSame(failed, retried, "a failed fetch must not leave the dead future in place");

        final UpdateChecker.RemoteVersion result = retried.get(WAIT_SECONDS, TimeUnit.SECONDS);
        assertEquals(UpdateChecker.BranchStatus.IDENTICAL, result.getBranchStatus(), "the next call must fetch again");
        verify(this.checker, times(2)).fetchDistance(anyString(), anyString());
    }

    private void awaitAsyncIdle() throws InterruptedException {
        final CountDownLatch idle = new CountDownLatch(1);
        this.async.execute(idle::countDown);
        assertTrue(idle.await(WAIT_SECONDS, TimeUnit.SECONDS), "the dev fetch task must finish before the next call");
    }
}
