package dev.essence.core.trade;

import org.junit.jupiter.api.Test;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

/**
 * TEMPORARY probe, not for commit: re-runs the whole {@link TradeManagerTest} class many times in one JVM so the
 * class's real teardown (one plugin load, thirty methods, {@code MockBukkit.unmock()}) happens again and again, and
 * prints the full cause stack of the first async task failure MockBukkit re-throws there.
 */
public class TradeFlakeProbe {

    private static final int RUNS = 25;

    @Test
    public void rerunTheTradeClassUntilAnAsyncTaskFails() {
        final long started = System.currentTimeMillis();
        for (int run = 1; run <= RUNS; run++) {
            final Throwable[] failure = new Throwable[1];
            final LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                    .selectors(DiscoverySelectors.selectClass(TradeManagerTest.class))
                    .build();
            final Launcher launcher = LauncherFactory.create();
            launcher.execute(request, new TestExecutionListener() {
                @Override
                public void executionFinished(final TestIdentifier id, final org.junit.platform.engine.TestExecutionResult result) {
                    if (result.getStatus() != org.junit.platform.engine.TestExecutionResult.Status.FAILED) {
                        return;
                    }
                    final Throwable thrown = result.getThrowable().orElse(null);
                    System.out.println("PROBE failure on " + id.getDisplayName() + " (" + id.getUniqueId() + "): " + thrown);
                    if (failure[0] == null) {
                        failure[0] = thrown;
                    }
                }
            });
            System.out.println("PROBE run " + run + "/" + RUNS + " finished at "
                    + (System.currentTimeMillis() - started) + " ms, failure: " + (failure[0] == null ? "none" : failure[0]));
            if (failure[0] != null) {
                for (Throwable t = failure[0]; t != null; t = t.getCause()) {
                    System.out.println("PROBE cause chain frame: " + t);
                    t.printStackTrace(System.out);
                }
                return;
            }
        }
    }
}
