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
package dev.essence.core.metrics;

/**
 * Shared, stable bucket boundaries for every numeric metric.
 *
 * <p>The labels are part of the public bStats vocabulary: once a label has
 * been shipped it must never change, or historical data splits into two
 * unrelated series.</p>
 */
public final class Buckets {

    private static final long[] UPPER_BOUNDS = {0L, 1L, 5L, 10L, 25L, 50L, 100L, 250L, 500L, 1000L, 5000L};
    private static final String[] LABELS = {"0", "1", "2-5", "6-10", "11-25", "26-50", "51-100", "101-250",
        "251-500", "501-1000", "1001-5000", "5000+"
    };
    private static final String NEGATIVE = "negative";
    private static final String UNKNOWN = "unknown";

    private Buckets() {
    }

    /**
     * Buckets a counter value into one of the shared labels.
     *
     * @param value the value to bucket, may be negative
     * @return a stable label
     */
    public static String bucket(final long value) {
        if (value < 0L) {
            return NEGATIVE;
        }
        for (int i = 0; i < UPPER_BOUNDS.length; i++) {
            if (value <= UPPER_BOUNDS[i]) {
                return LABELS[i];
            }
        }
        return LABELS[LABELS.length - 1];
    }

    /**
     * Buckets a TPS reading into the fixed TPS bands.
     *
     * @param tps ticks per second, may be NaN
     * @return a stable label
     */
    public static String tpsBand(final double tps) {
        if (Double.isNaN(tps) || tps < 0) {
            return UNKNOWN;
        }
        if (tps < 15.0) {
            return "<15";
        }
        if (tps < 18.0) {
            return "15-18";
        }
        if (tps < 19.5) {
            return "18-19.5";
        }
        return "19.5+";
    }

    /**
     * All bucket labels in ascending order, for tests and documentation.
     *
     * @return a copy of the labels
     */
    public static String[] labels() {
        final String[] copy = new String[LABELS.length + 1];
        System.arraycopy(LABELS, 0, copy, 0, LABELS.length);
        copy[LABELS.length] = NEGATIVE;
        return copy;
    }
}
