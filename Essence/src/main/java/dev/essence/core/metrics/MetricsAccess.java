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

import dev.essence.core.Essence;

/**
 * Small, null-safe bridge used by feature code to record a counter.
 *
 * <p>Callers never pass text: only a metric name from {@link MetricsCatalog}.</p>
 */
public final class MetricsAccess {

    private MetricsAccess() {
    }

    /**
     * Increments a counter when metrics are available.
     *
     * @param essence the core plugin, or any object that may be one
     * @param name the metric name
     */
    public static void increment(final Object essence, final String name) {
        add(essence, name, 1L);
    }

    /**
     * Adds to a counter when metrics are available.
     *
     * @param essence the core plugin, or any object that may be one
     * @param name the metric name
     * @param delta the amount to add
     */
    public static void add(final Object essence, final String name, final long delta) {
        if (!(essence instanceof Essence)) {
            return;
        }
        final MetricsWrapper wrapper = ((Essence) essence).getMetrics();
        if (wrapper != null) {
            wrapper.getRegistry().add(name, delta);
        }
    }
}
