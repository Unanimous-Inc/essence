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
package dev.essence.core.utils;

/**
 * The one compact shape every refusal names a wait with: {@code 1m 5s}, {@code 45s}, {@code 2h 3m}, {@code 1d 2h}.
 *
 * <p>Cooldowns, rate limits and timers all show the remaining time through this class so a player reads the same
 * label whichever command refused them, and a test can pin one shape instead of one per command.</p>
 */
public final class DurationFormat {

    private DurationFormat() {
    }

    /**
     * A compact label of days, hours, minutes and seconds for a duration.
     *
     * @param millis the duration in milliseconds
     * @return the label, {@code 0s} when the duration is zero or negative
     */
    public static String format(final long millis) {
        long left = Math.max(0L, millis) / 1000L;
        final long days = left / 86400L;
        left %= 86400L;
        final long hours = left / 3600L;
        left %= 3600L;
        final long minutes = left / 60L;
        final long seconds = left % 60L;
        final StringBuilder label = new StringBuilder();
        if (days > 0L) {
            label.append(days).append('d').append(' ');
        }
        if (hours > 0L) {
            label.append(hours).append('h').append(' ');
        }
        if (minutes > 0L) {
            label.append(minutes).append('m').append(' ');
        }
        if (seconds > 0L || label.length() == 0) {
            label.append(seconds).append('s');
        }
        return label.toString().trim();
    }

    /**
     * A compact label for a duration given in whole seconds.
     *
     * @param seconds the duration in seconds
     * @return the label
     */
    public static String formatSeconds(final long seconds) {
        return format(seconds * 1000L);
    }

    /**
     * A compact label of a duration rounded up to the next whole second, so a wait that has not yet reached a full
     * second still reads as one.
     *
     * @param millis the duration in milliseconds
     * @return the label, {@code 1s} when the duration is positive but under a second, {@code 0s} at zero
     */
    public static String formatCeiling(final long millis) {
        final long seconds = (Math.max(0L, millis) + 999L) / 1000L;
        return format(seconds * 1000L);
    }
}
