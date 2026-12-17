package dev.essence.core.trade;

import org.junit.jupiter.api.Test;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.launcher.Launcher;
import org.junit.platform.launcher.LauncherDiscoveryRequest;
import org.junit.platform.launcher.TestExecutionListener;
import org.junit.platform.launcher.TestIdentifier;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;

import static org.junit.platform.engine.discovery.ClassNameFilter.excludeClassNamePatterns;

/**
 * TEMPORARY probe, not for commit: runs the whole test package several times in this JVM and prints the full cause
 * stack of any failure, so the async task MockBukkit re-throws at a class teardown can be named.
 */
public class TradeFlakeProbe {

    private static final int RUNS = 4;

    @Test
    public void rerunTheSuiteUntilAnAsyncTaskFails() {
        final long started = System.currentTimeMillis();
        for (int run = 1; run <= RUNS; run++) {
            final Throwable[] failure = new Throwable[1];
            final LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                    .selectors(DiscoverySelectors.selectPackage("dev.essence.core"))
                    .filters(excludeClassNamePatterns(".*TradeFlakeProbe"))
                    .build();
            final Launcher launcher = LauncherFactory.create();
            launcher.execute(request, new TestExecutionListener() {
                @Override
                public void executionFinished(final TestIdentifier id, final org.junit.platform.engine.TestExecutionResult result) {
                    if (result.getStatus() != org.junit.platform.engine.TestExecutionResult.Status.FAILED) {
                        return;
                    }
                    final Throwable thrown = result.getThrowable().orElse(null);
                    System.out.println("PROBE failure on " + id.getDisplayName() + " / " + id.getUniqueId() + ": " + thrown);
                    if (thrown != null) {
                        thrown.printStackTrace(System.out);
                        for (Throwable t = thrown.getCause(); t != null; t = t.getCause()) {
                            System.out.println("PROBE cause: " + t);
                            t.printStackTrace(System.out);
                        }
                    }
                    if (failure[0] == null) {
                        failure[0] = thrown;
                    }
                }
            });
            System.out.println("PROBE suite run " + run + "/" + RUNS + " finished at "
                    + (System.currentTimeMillis() - started) + " ms, failures: " + (failure[0] == null ? "none" : failure[0]));
            if (failure[0] != null) {
                return;
            }
        }
    }
}
