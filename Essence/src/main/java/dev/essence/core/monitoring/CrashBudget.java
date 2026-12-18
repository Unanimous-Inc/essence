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

/**
 * The hourly ceiling on reports, so one broken server cannot flood the project.
 *
 * <p>Twenty events per window are allowed through; every one after that is dropped and counted. The window is an
 * hour of wall clock from the moment the budget was created, and it resets itself when it ends: no restart and no
 * task of its own, because the caller checks it when it reports and when the plugin's own timer ticks.</p>
 *
 * <p>The counts live here rather than in the reporter so that the rule can be read and tested without a Sentry
 * client, and the clock is passed in rather than read so a test can move it.</p>
 */
final class CrashBudget {

    /** How many events one window may send. */
    static final int EVENTS_PER_WINDOW = 20;

    private static final long WINDOW_MILLIS = 60L * 60L * 1000L;

    private long windowStart;
    private int sent;
    private int dropped;

    CrashBudget(final long windowStart) {
        this.windowStart = windowStart;
    }

    /**
     * Claims one event from the window.
     *
     * @return true when the event may be sent, false when it is over the budget and has to be dropped
     */
    synchronized boolean take() {
        if (this.sent < EVENTS_PER_WINDOW) {
            this.sent++;
            return true;
        }
        this.dropped++;
        return false;
    }

    /**
     * Ends the window when an hour has passed, and starts a new one.
     *
     * @param now the current time in millis
     * @return how many events were dropped in the window that just ended, zero when no window ended
     */
    synchronized int roll(final long now) {
        if (now - this.windowStart < WINDOW_MILLIS) {
            return 0;
        }
        final int droppedInWindow = this.dropped;
        this.windowStart = now;
        this.sent = 0;
        this.dropped = 0;
        return droppedInWindow;
    }

    /**
     * How many events the current window has dropped so far.
     *
     * @return the drop count
     */
    synchronized int dropped() {
        return this.dropped;
    }

    /**
     * Starts a fresh window, dropping what the last one counted.
     *
     * @param now the current time in millis
     */
    synchronized void reset(final long now) {
        this.windowStart = now;
        this.sent = 0;
        this.dropped = 0;
    }
}
