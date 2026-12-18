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

import dev.essence.core.Essence;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventException;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.plugin.EventExecutor;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredListener;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The one door between Essence and Sentry.
 *
 * <p>Reporting is on by default, but everything here is inert the moment either {@code sentry.enabled} is false or
 * {@code sentry.dsn} is empty: no client, no thread, no traffic and no line. {@link #capture} is the whole reporting
 * API, so a call site is one line and costs a volatile read when the client is off.</p>
 *
 * <p>Two rules sit between a failure and the network. Only a failure with a frame in this plugin's own code is
 * Essence's crash ({@link EssenceCrashFilter}); anything thrown entirely inside another plugin, the server or a
 * shaded library is dropped before it is queued. And at most {@link CrashBudget#EVENTS_PER_WINDOW} events go out per
 * hour, so a server that has gone wrong cannot flood the project.</p>
 *
 * <p>A test run never sends anything: with {@link Essence#TESTING} set, {@link #configure} stops before the SDK is
 * touched, whatever the configuration says, so no client, thread, connection or install id exists in the suite.</p>
 */
public final class SentryReporter {

    private static final Object LOCK = new Object();
    /** Where a warning goes when there is no plugin to log through yet. */
    private static final Logger FALLBACK = Logger.getLogger("Essence");
    private static final CrashBudget BUDGET = new CrashBudget(System.currentTimeMillis());

    private static volatile SentryBridge bridge;
    private static volatile Plugin owner;
    /** The switch pair the last decision was made from, so a reload that changes neither does nothing. */
    private static volatile String applied = "";

    private SentryReporter() {
    }

    /**
     * Starts, stops or leaves alone the client for the configuration as it stands now.
     *
     * <p>Called on enable and after every reload that re-reads {@code config.yml}. Either switch turns reporting off:
     * {@code enabled: false} or an empty DSN stops a running client and starts nothing. A DSN that cannot parse is
     * refused with one warning line and leaves the plugin running.</p>
     *
     * @param plugin the plugin the reports are for
     * @param enabled the {@code sentry.enabled} value
     * @param configuredDsn the {@code sentry.dsn} value
     * @param release the plugin version the events are filed under
     */
    public static void configure(final Plugin plugin, final boolean enabled, final String configuredDsn,
                                 final String release) {
        final String dsn = configuredDsn == null ? "" : configuredDsn.trim();
        final String state = enabled + "|" + dsn;
        synchronized (LOCK) {
            if (state.equals(applied)) {
                return;
            }
            stop();
            applied = state;
            if (!enabled || dsn.isEmpty()) {
                return;
            }
            final String problem = problemWith(dsn);
            if (problem != null) {
                warn(plugin, "Sentry crash reporting is off: sentry.dsn is not a usable DSN (" + problem + ").");
                return;
            }
            if (Essence.TESTING) {
                // A test must never phone home, whatever the shipped defaults say. Stopping here means no client, no
                // thread, no socket and no install id file, and it is the only place a client can be created.
                return;
            }
            try {
                bridge = SentryBridge.open(dsn, release, InstallIdentity.resolve(plugin.getDataFolder()),
                        Bukkit.getName(), Bukkit.getBukkitVersion(), new SentrySdkLog(plugin.getLogger()));
                owner = plugin;
            } catch (final Throwable failure) {
                // The SDK is shaded into this jar, but a server it cannot run on must still start the plugin: anything
                // the SDK throws here, LinkageError included, costs the reporter and nothing else.
                stop();
                warn(plugin, "Sentry crash reporting is off: the client could not start ("
                        + failure.getClass().getSimpleName() + ").");
            }
        }
    }

    /**
     * Reports one failure, when a client is running and the failure is this plugin's.
     *
     * <p>A failure with no frame in this plugin's code is dropped here, before it reaches the queue; the SDK's
     * {@code beforeSend} applies the same rule again to the frames it is about to send.</p>
     *
     * @param failure the failure to report
     * @param where the command label or entry point it came out of, never an argument or a player
     */
    public static void capture(final Throwable failure, final String where) {
        final SentryBridge current = bridge;
        if (current == null || failure == null || !EssenceCrashFilter.causedByEssence(failure)) {
            return;
        }
        synchronized (LOCK) {
            endWindowIfDue(System.currentTimeMillis());
            if (!BUDGET.take()) {
                return;
            }
        }
        current.capture(failure, where);
    }

    /**
     * Ends an expired budget window, so its dropped count is reported even when nothing follows it.
     *
     * <p>Called from the plugin's own timer; it starts no task and does nothing while a window is running.</p>
     */
    public static void tick() {
        synchronized (LOCK) {
            endWindowIfDue(System.currentTimeMillis());
        }
    }

    /**
     * Whether a client is running.
     *
     * @return true while reports would be sent
     */
    public static boolean isActive() {
        return bridge != null;
    }

    /**
     * Flushes what is queued and stops the client.
     *
     * <p>Safe on a reporter that was never started, which is what a disable after a start-up that failed needs. A
     * window that ends with reports dropped says so once, here or at the hour's own end, never once per drop.</p>
     */
    public static void shutdown() {
        synchronized (LOCK) {
            final int dropped = BUDGET.dropped();
            if (dropped > 0) {
                warn(owner, "Essence dropped " + dropped + " crash report(s) this hour: at most "
                        + CrashBudget.EVENTS_PER_WINDOW + " are sent per hour.");
            }
            BUDGET.reset(System.currentTimeMillis());
            stop();
            applied = "";
        }
    }

    /**
     * Wraps a task the plugin starts so a failure that escapes it is reported before the scheduler logs it.
     *
     * @param where the entry point the task belongs to
     * @param task the task to run
     * @return a task that reports and then rethrows, leaving the server's own handling exactly as it was
     */
    public static Runnable guard(final String where, final Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (final RuntimeException | Error failure) {
                capture(failure, where);
                throw failure;
            }
        };
    }

    /**
     * Puts a reporting executor in front of every listener this plugin has registered.
     *
     * <p>The server catches a listener's failure, logs it and keeps it, so a wrapper is the only place that sees it.
     * Each registration is re-registered with the same listener, priority, plugin and cancel setting and an executor
     * that calls the original one: event delivery is otherwise untouched, and a listener registered twice by a reload
     * is not wrapped twice.</p>
     *
     * @param plugin the plugin whose listeners to wrap
     */
    public static void wrapListeners(final Plugin plugin) {
        for (final HandlerList handlers : HandlerList.getHandlerLists()) {
            for (final RegisteredListener registered : handlers.getRegisteredListeners()) {
                if (registered.getPlugin() != plugin || registered.getExecutor() instanceof ListenerGuard) {
                    continue;
                }
                handlers.unregister(registered);
                handlers.register(new RegisteredListener(registered.getListener(),
                        new ListenerGuard(registered.getExecutor(), registered.getListener()),
                        registered.getPriority(), registered.getPlugin(), registered.isIgnoringCancelled()));
            }
        }
    }

    private static void endWindowIfDue(final long now) {
        final int dropped = BUDGET.roll(now);
        if (dropped > 0) {
            warn(owner, "Essence dropped " + dropped + " crash report(s) in the hour that just ended: at most "
                    + CrashBudget.EVENTS_PER_WINDOW + " are sent per hour.");
        }
    }

    private static void stop() {
        final SentryBridge current = bridge;
        bridge = null;
        owner = null;
        if (current != null) {
            current.close();
        }
    }

    /**
     * What is wrong with a DSN before it is handed to the SDK, or null when it has the shape a DSN has.
     *
     * <p>Sentry's own parser is package-private, and its refusal reaches a logger that prints to {@code System.out},
     * so the shape is checked here instead and the refusal is one line of ours. The DSN itself is never printed: it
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
        final Logger logger = plugin == null ? FALLBACK : plugin.getLogger();
        logger.log(Level.WARNING, message);
    }

    /**
     * Calls a listener's real executor and reports what it throws, then rethrows it so the server's own error path runs
     * unchanged.
     */
    private static final class ListenerGuard implements EventExecutor {

        private final EventExecutor delegate;
        private final String where;

        private ListenerGuard(final EventExecutor delegate, final Listener listener) {
            this.delegate = delegate;
            this.where = listener.getClass().getSimpleName();
        }

        @Override
        public void execute(final Listener listener, final Event event) throws EventException {
            try {
                this.delegate.execute(listener, event);
            } catch (final EventException raised) {
                capture(raised.getCause() == null ? raised : raised.getCause(), this.where);
                throw raised;
            }
        }
    }
}
