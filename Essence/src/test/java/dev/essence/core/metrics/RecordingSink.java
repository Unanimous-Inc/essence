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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Records charts instead of sending them, so tests never construct bStats. */
public final class RecordingSink implements MetricsSink {

    private final Map<String, CustomChart> charts = new LinkedHashMap<>();

    @Override
    public void addChart(final String id, final CustomChart chart) {
        this.charts.put(id, chart);
    }

    public Map<String, CustomChart> getCharts() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(this.charts));
    }
}
