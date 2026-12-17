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
 * that the drain this branch adds leaves nothing behind.
 */
public class TradeFlakeProbe {

    private static final int ITERATIONS = 30;

    @Test
    public void measureWhatTheQuitPathLeavesRunning() {
        final ServerMock server = MockBukkit.mock();
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        int inFlight = 0;
        int stillQueuedAfterDrain = 0;
        for (int i = 0; i < ITERATIONS; i++) {
            final PlayerMock player = server.addPlayer("Probe" + i);
            ess.getUser(player);
            player.disconnect();
            final int queued = server.getScheduler().getNumberOfQueuedAsyncTasks();
            final int running = server.getScheduler().getActiveWorkers().size();
            if (queued + running > 0) {
                inFlight++;
            }
            server.getScheduler().waitAsyncTasksFinished();
            EssenceConfiguration.flushPendingWrites();
            stillQueuedAfterDrain += server.getScheduler().getNumberOfQueuedAsyncTasks()
                    + server.getScheduler().getActiveWorkers().size();
            System.out.println("PROBE iteration " + i + ": queued right after the disconnect = " + queued
                    + ", running = " + running + ", after the drain = "
                    + (server.getScheduler().getNumberOfQueuedAsyncTasks() + server.getScheduler().getActiveWorkers().size()));
        }
        System.out.println("PROBE TEST RESULT: " + inFlight + "/" + ITERATIONS
                + " disconnects left async work in flight at the end of the test, " + stillQueuedAfterDrain
                + " left anything after the drain");
        MockBukkit.unmock();
        Essence.TESTING = false;
    }
}
