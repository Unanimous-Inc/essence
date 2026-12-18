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
import io.sentry.SentryEvent;
import io.sentry.protocol.SentryException;
import io.sentry.protocol.SentryStackFrame;
import io.sentry.protocol.SentryStackTrace;

import java.util.List;

/**
 * The only class that touches the Sentry SDK.
 *
 * <p>It is loaded only once the client is about to start, and the tests never get that far, so a test run or a server
 * with reporting off never loads a class of the shaded SDK. Every option below is set explicitly, including the ones
 * whose default already agrees, so an SDK upgrade that changes a default cannot change what this plugin sends.</p>
 */
final class SentryBridge {

    /** How long a disable waits for the queue to drain, so a shutdown does not hang on an unreachable host. */
    private static final long CLOSE_TIMEOUT_MILLIS = 2000L;
    /** The tag naming the feature the failure came out of, the only per-event tag this plugin sets. */
    private static final String TAG_FEATURE = "feature";
    private static final String TAG_SERVER = "server";
    private static final String TAG_MINECRAFT = "minecraft";

    private SentryBridge() {
    }

    /**
     * Starts the client and returns the handle that reports through it.
     *
     * @param dsn the DSN the reports go to
     * @param release the plugin version
     * @param installId the random install id that stands in for a server name
     * @param server the server software the plugin runs on
     * @param minecraft the server version it runs on
     * @param sdkLogger where the SDK's own diagnostics go
     * @return the running client
     */
    static SentryBridge open(final String dsn, final String release, final String installId, final String server,
                             final String minecraft, final ILogger sdkLogger) {
        Sentry.init(options -> {
            options.setDsn(dsn);
            options.setRelease(release);
            options.setEnvironment("production");
            // A random install id, never the hostname: attachServerName is on, so the value set here is the value sent.
            options.setServerName(installId);
            options.setAttachServerName(true);
            // No PII, no user block, no request block, no IP. Set, not inherited.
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
            options.setBeforeBreadcrumb((breadcrumb, hint) -> null);
            // The second fence behind EssenceCrashFilter: an event whose frames are all in somebody else's code is
            // dropped here, where the frames being judged are the frames that would be sent.
            options.setBeforeSend((event, hint) -> hasEssenceFrame(event) ? event : null);
            options.setEnableShutdownHook(false);
            options.setDebug(false);
            options.setLogger(sdkLogger);
            options.setShutdownTimeoutMillis(CLOSE_TIMEOUT_MILLIS);
        });
        Sentry.configureScope(scope -> {
            scope.setTag(TAG_SERVER, server);
            scope.setTag(TAG_MINECRAFT, minecraft);
        });
        return new SentryBridge();
    }

    /**
     * Reports one failure, tagged with the feature it came out of.
     *
     * @param failure the failure to report
     * @param where the command label or entry point, never an argument
     */
    void capture(final Throwable failure, final String where) {
        Sentry.withScope(scope -> {
            scope.setTag(TAG_FEATURE, where);
            Sentry.captureException(failure);
        });
    }

    /**
     * Drains the queue for a bounded time and stops the client.
     */
    void close() {
        Sentry.close();
    }

    /**
     * Whether the event's own frames include one of this plugin's classes.
     *
     * <p>{@code SentryEvent} does not carry the thrown object in this SDK version, so the frames of the exceptions it
     * does carry are what the rule is applied to.</p>
     *
     * @param event the event about to be sent
     * @return true when it is Essence's crash
     */
    private static boolean hasEssenceFrame(final SentryEvent event) {
        final List<SentryException> exceptions = event.getExceptions();
        if (exceptions == null) {
            return false;
        }
        for (final SentryException thrown : exceptions) {
            final SentryStackTrace trace = thrown == null ? null : thrown.getStacktrace();
            final List<SentryStackFrame> frames = trace == null ? null : trace.getFrames();
            if (frames == null) {
                continue;
            }
            for (final SentryStackFrame frame : frames) {
                final String module = frame == null ? null : frame.getModule();
                if (module != null && module.startsWith(EssenceCrashFilter.OWN_PACKAGE)) {
                    return true;
                }
            }
        }
        return false;
    }
}
