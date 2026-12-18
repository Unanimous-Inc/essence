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

import org.bukkit.plugin.Plugin;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;

/**
 * The one door between Essence and Sentry.
 *
 * <p>Everything here is inert until an operator puts a DSN in {@code config.yml}: with no DSN no Sentry class is
 * loaded, no thread is started and no line is logged, which is the state every server ships in. {@link #capture} is
 * the whole reporting API, so a call site is one line and costs a volatile read when the client is off.</p>
 *
 * <p>The privacy posture lives in one place, {@link SentryBridge#open}: PII off, tracing off, session tracking off,
 * breadcrumbs off, and the server name is a random install id rather than the hostname. Nothing here reads
 * {@code SENTRY_*} environment variables or a {@code sentry.properties} file, so an operator cannot switch reporting
 * on from outside {@code config.yml}.</p>
 */
public final class SentryReporter {

    private static final Object LOCK = new Object();
    /**
     * The failures an explicit {@link #capture} call already sent, so the log handler does not send the same thrown
     * object a second time when the plugin logs it a moment later. Weak, because a reported failure must not be kept
     * alive for the life of the server.
     */
    private static final Map<Throwable, Boolean> REPORTED = Collections.synchronizedMap(new WeakHashMap<Throwable, Boolean>());
    private static volatile SentryBridge bridge;
    private static volatile Plugin owner;
    private static volatile String appliedDsn = "";
    private static volatile Handler logCapture;

    private SentryReporter() {
    }

    /**
     * Starts, stops or leaves alone the Sentry client for the DSN the configuration holds now.
     *
     * <p>Called on enable and after every reload that re-reads {@code config.yml}. An empty DSN stops a running client
     * and starts nothing; a DSN that cannot start is refused with one warning line and leaves the plugin running.</p>
     *
     * @param plugin the plugin the client reports for
     * @param configuredDsn the {@code sentry.dsn} value, empty when crash reporting is off
     * @param release the value the events are filed under, the plugin version
     */
    public static void configure(final Plugin plugin, final String configuredDsn, final String release) {
        final String dsn = configuredDsn == null ? "" : configuredDsn.trim();
        synchronized (LOCK) {
            // The DSN that was already acted on, refused ones included: a reload of a file that still holds a bad DSN
            // says nothing new, and nothing retries in a loop.
            if (dsn.equals(appliedDsn)) {
                return;
            }
            stop();
            appliedDsn = dsn;
            if (dsn.isEmpty()) {
                return;
            }
            final String problem = problemWith(dsn);
            if (problem != null) {
                warn(plugin, "Sentry crash reporting is off: sentry.dsn is not a usable DSN (" + problem + ").");
                return;
            }
            try {
                bridge = SentryBridge.open(dsn, release, InstallIdentity.resolve(plugin.getDataFolder()),
                        new SentrySdkLog(plugin.getLogger()));
                logCapture = new LogCapture();
                plugin.getLogger().addHandler(logCapture);
                owner = plugin;
            } catch (final Throwable failure) {
                // The SDK is shaded into this jar, but a server it cannot run on must still start the plugin it was
                // given: anything the SDK throws here, LinkageError included, costs the reporter and nothing else.
                stop();
                warn(plugin, "Sentry crash reporting is off: the client could not start ("
                        + failure.getClass().getSimpleName() + ").");
            }
        }
    }

    /**
     * Reports one failure, when a client is running.
     *
     * @param failure the failure to report
     * @param where the plugin entry point it came out of, a fixed word such as {@code command:home} or {@code timer}
     */
    public static void capture(final Throwable failure, final String where) {
        final SentryBridge current = bridge;
        if (current == null || failure == null) {
            return;
        }
        REPORTED.put(failure, Boolean.TRUE);
        current.capture(failure, where);
    }

    /**
     * Whether a Sentry client is running.
     *
     * @return true while events would be sent
     */
    public static boolean isActive() {
        return bridge != null;
    }

    /**
     * Flushes what is queued and stops the client.
     *
     * <p>Safe to call on a reporter that was never started, which is what a disable after a start-up that failed needs.
     * </p>
     */
    public static void shutdown() {
        synchronized (LOCK) {
            stop();
            appliedDsn = "";
        }
    }

    private static void stop() {
        final Handler handler = logCapture;
        final Plugin plugin = owner;
        logCapture = null;
        owner = null;
        if (handler != null && plugin != null) {
            plugin.getLogger().removeHandler(handler);
        }
        final SentryBridge current = bridge;
        bridge = null;
        if (current != null) {
            current.close();
        }
    }

    /**
     * What is wrong with a DSN before it is handed to the SDK, or null when it has the shape a DSN has.
     *
     * <p>Sentry's own parser is package-private, and its refusal reaches a logger that prints to {@code System.out}, so
     * the shape is checked here instead and the refusal is one line of ours. The DSN itself is never printed: it
     * carries the project key.</p>
     *
     * @param dsn the configured value
     * @return the reason it cannot be used, in a few words
     */
    private static String problemWith(final String dsn) {
        final URI uri;
        try {
            uri = new URI(dsn);
        } catch (final URISyntaxException invalid) {
            return "it is not a URL";
        }
        final String scheme = uri.getScheme();
        if (scheme == null || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            return "its scheme is not http or https";
        }
        if (uri.getRawUserInfo() == null || uri.getRawUserInfo().isEmpty()) {
            return "it carries no key";
        }
        if (uri.getHost() == null || uri.getHost().isEmpty()) {
            return "it names no host";
        }
        final String path = uri.getPath();
        if (path == null || path.isEmpty() || "/".equals(path)) {
            return "it ends without a project id";
        }
        return null;
    }

    private static void warn(final Plugin plugin, final String message) {
        plugin.getLogger().warning(message);
    }

    /**
     * Reports the failures the plugin logs and never catches itself — an event handler, a scheduled task, a backup
     * thread — which reach the console through the plugin's own logger with the thrown object attached.
     */
    private static final class LogCapture extends Handler {

        private LogCapture() {
            this.setLevel(Level.WARNING);
        }

        @Override
        public void publish(final LogRecord record) {
            if (record == null || !this.isLoggable(record)) {
                return;
            }
            final Throwable thrown = record.getThrown();
            if (thrown == null || REPORTED.containsKey(thrown)) {
                return;
            }
            capture(thrown, "logged");
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }
    }
}
