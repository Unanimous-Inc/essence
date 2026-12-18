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
package dev.essence.core.monitoring;

import io.sentry.ILogger;
import io.sentry.Sentry;

/**
 * The only class that touches the Sentry SDK.
 *
 * <p>It is loaded only when an operator set a DSN, so a server that never did never loads a class of the shaded SDK.
 * The options set here are the privacy posture: every one of them is set explicitly, including the ones whose default
 * already agrees, so an SDK upgrade that changes a default cannot change what this plugin sends.</p>
 */
final class SentryBridge {

    /** How long a disable waits for the queue to drain, so a shutdown does not hang on an unreachable host. */
    private static final long CLOSE_TIMEOUT_MILLIS = 2000L;

    private SentryBridge() {
    }

    /**
     * Starts the client and returns the handle that reports through it.
     *
     * @param dsn the DSN the operator set
     * @param release the plugin version
     * @param installId the stable install id that stands in for a server name
     * @param sdkLogger where the SDK's own diagnostics go
     * @return the running client
     */
    static SentryBridge open(final String dsn, final String release, final String installId, final ILogger sdkLogger) {
        Sentry.init(options -> {
            options.setDsn(dsn);
            options.setRelease(release);
            options.setEnvironment("production");
            options.setServerName(installId);
            options.setAttachServerName(true);
            // No PII, no per-event user, no IP, no cookies, no request data. Set, not inherited.
            options.setSendDefaultPii(false);
            options.getDataCollection().setUserInfo(Boolean.FALSE);
            // Configuration may only come from config.yml: no sentry.properties, no system properties, no SENTRY_*.
            options.setEnableExternalConfiguration(false);
            // The plugin reports from its own entry points; a JVM-wide hook would also report other plugins' failures.
            options.setEnableUncaughtExceptionHandler(false);
            // Crash reports only: no tracing, no profiling, no sessions, no client reports, no breadcrumbs.
            options.setTracesSampleRate(null);
            options.setProfileSessionSampleRate(null);
            options.setEnableAutoSessionTracking(false);
            options.setSendClientReports(false);
            options.setMaxBreadcrumbs(0);
            options.setEnableShutdownHook(false);
            options.setDebug(false);
            options.setLogger(sdkLogger);
            options.setShutdownTimeoutMillis(CLOSE_TIMEOUT_MILLIS);
        });
        return new SentryBridge();
    }

    /**
     * Reports one failure, tagged with the entry point it came out of.
     *
     * @param failure the failure to report
     * @param where the entry point
     */
    void capture(final Throwable failure, final String where) {
        Sentry.withScope(scope -> {
            scope.setTag("where", where);
            Sentry.captureException(failure);
        });
    }

    /**
     * Drains the queue for a bounded time and stops the client.
     */
    void close() {
        Sentry.close();
    }
}
