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

import org.bstats.bukkit.Metrics;
import org.bstats.charts.CustomChart;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The only class that talks to bStats directly.
 */
public final class BStatsSink implements MetricsSink {

    private final Metrics metrics;

    /**
     * Wraps an existing bStats instance.
     *
     * @param metrics the bStats instance
     */
    public BStatsSink(final Metrics metrics) {
        this.metrics = metrics;
    }

    /**
     * Creates a bStats instance for a plugin.
     *
     * @param plugin the owning plugin
     * @param pluginId the bStats id
     * @return a sink backed by bStats
     */
    public static BStatsSink create(final JavaPlugin plugin, final int pluginId) {
        return new BStatsSink(new Metrics(plugin, pluginId));
    }

    @Override
    public void addChart(final String id, final CustomChart chart) {
        this.metrics.addCustomChart(chart);
    }
}
