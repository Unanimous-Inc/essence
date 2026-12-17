package dev.essence.core.commands;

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
 * TEMPORARY probe, not for commit: re-runs the real {@link HomeCommandsTest} class many times in one JVM so its
 * teardown is exercised repeatedly, and prints the full stack of any failure. Paired with the temporary
 * ASYNC-PROBE in {@code Essence.runTaskAsynchronously}, a failure prints the async task's own stack.
 */
public class HomeFlakeProbe {

    private static final int RUNS = 40;

    @Test
    public void rerunTheHomeClassUntilAnAsyncTaskFails() {
        final long started = System.currentTimeMillis();
        for (int run = 1; run <= RUNS; run++) {
            final Throwable[] failure = new Throwable[1];
            final LauncherDiscoveryRequest request = LauncherDiscoveryRequestBuilder.request()
                    .selectors(DiscoverySelectors.selectClass(HomeCommandsTest.class))
                    .filters(excludeClassNamePatterns(".*HomeFlakeProbe"))
                    .build();
            final Launcher launcher = LauncherFactory.create();
            launcher.execute(request, new TestExecutionListener() {
                @Override
                public void executionFinished(final TestIdentifier id,
                        final org.junit.platform.engine.TestExecutionResult result) {
                    if (result.getStatus() != org.junit.platform.engine.TestExecutionResult.Status.FAILED) {
                        return;
                    }
                    final Throwable thrown = result.getThrowable().orElse(null);
                    System.out.println("PROBE failure on " + id.getDisplayName() + ": " + thrown);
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
            System.out.println("PROBE run " + run + "/" + RUNS + " at " + (System.currentTimeMillis() - started)
                    + " ms, failure: " + (failure[0] == null ? "none" : failure[0]));
            if (failure[0] != null) {
                return;
            }
        }
    }
}
