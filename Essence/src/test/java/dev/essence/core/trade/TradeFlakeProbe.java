package dev.essence.core.trade;

import dev.essence.core.Essence;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/**
 * TEMPORARY probe, not for commit: measures how often a player disconnect - the only thing in
 * {@link TradeManagerTest} that hands work to the async pool - is still running when the test that made it ends, and
 * that the wait this branch adds leaves nothing behind.
 */
public class TradeFlakeProbe {

    private static final int ITERATIONS = 30;

    @Test
    public void measureWhatTheQuitPathLeavesRunning() {
        final ServerMock server = MockBukkit.mock();
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        int inFlight = 0;
        int stillBusyAfterWait = 0;
        for (int i = 0; i < ITERATIONS; i++) {
            final PlayerMock player = server.addPlayer("Probe" + i);
            ess.getUser(player);
            player.disconnect();
            final int queued = busy(server);
            if (queued > 0) {
                inFlight++;
            }
            waitForPool(server);
            EssenceConfiguration.flushPendingWrites();
            stillBusyAfterWait += busy(server);
            System.out.println("PROBE iteration " + i + ": busy right after the disconnect = " + queued
                    + ", busy after the wait = " + busy(server));
        }
        System.out.println("PROBE TEST RESULT: " + inFlight + "/" + ITERATIONS
                + " disconnects left async work in flight at the end of the test, " + stillBusyAfterWait
                + " left anything after the wait");
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private static int busy(final ServerMock server) {
        return server.getScheduler().getNumberOfQueuedAsyncTasks() + server.getScheduler().getActiveWorkers().size();
    }

    private static void waitForPool(final ServerMock server) {
        final long deadline = System.currentTimeMillis() + 10000L;
        while (System.currentTimeMillis() < deadline && busy(server) > 0) {
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
