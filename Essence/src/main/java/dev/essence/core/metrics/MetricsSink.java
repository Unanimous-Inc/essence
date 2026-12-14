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

import org.bstats.charts.CustomChart;

/**
 * Destination for anonymous charts.
 *
 * <p>Keeping this interface between the metrics layer and bStats lets tests
 * record charts without ever constructing a bStats object.</p>
 */
public interface MetricsSink {

    /**
     * Adds one chart.
     *
     * @param id the stable chart id
     * @param chart the chart to send
     */
    void addChart(String id, CustomChart chart);
}
