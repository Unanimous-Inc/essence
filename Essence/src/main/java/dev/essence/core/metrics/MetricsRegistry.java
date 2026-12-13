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

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Thread-safe home for every number Essence wants to report.
 *
 * <p>Write paths are lock-free ({@link LongAdder}); read paths never touch
 * Bukkit. Gauge suppliers are expected to read a field the main thread has
 * already refreshed, not to query the server themselves.</p>
 */
public final class MetricsRegistry {

    private final ConcurrentMap<String, LongAdder> counters = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, LongSupplier> gauges = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Supplier<String>> stringGauges = new ConcurrentHashMap<>();

    /**
     * Increments a counter by one.
     *
     * @param name the metric name
     */
    public void increment(final String name) {
        this.add(name, 1L);
    }

    /**
     * Adds a delta to a counter.
     *
     * @param name the metric name
     * @param delta the amount to add, may be negative
     */
    public void add(final String name, final long delta) {
        this.counters.computeIfAbsent(name, key -> new LongAdder()).add(delta);
    }

    /**
     * Reads a counter without creating it.
     *
     * @param name the metric name
     * @return the current sum, or zero
     */
    public long counter(final String name) {
        final LongAdder adder = this.counters.get(name);
        return adder == null ? 0L : adder.sum();
    }

    /**
     * Registers or replaces a numeric gauge.
     *
     * <p>The supplier must be cheap and must never call Bukkit API.</p>
     *
     * @param name the metric name
     * @param supplier the supplier
     */
    public void setGauge(final String name, final LongSupplier supplier) {
        this.gauges.put(name, Objects.requireNonNull(supplier, "supplier"));
    }

    /**
     * Registers or replaces a closed-vocabulary string gauge.
     *
     * @param name the metric name
     * @param supplier the supplier
     */
    public void setStringGauge(final String name, final Supplier<String> supplier) {
        this.stringGauges.put(name, Objects.requireNonNull(supplier, "supplier"));
    }

    /**
     * Reads a numeric value, preferring counters over gauges.
     *
     * @param name the metric name
     * @return the value, or zero when unknown
     */
    public long value(final String name) {
        final LongAdder adder = this.counters.get(name);
        if (adder != null) {
            return adder.sum();
        }
        final LongSupplier gauge = this.gauges.get(name);
        if (gauge == null) {
            return 0L;
        }
        try {
            return gauge.getAsLong();
        } catch (final Throwable ignored) {
            return 0L;
        }
    }

    /**
     * Reads a string value.
     *
     * @param name the metric name
     * @param fallback the value to use when the gauge is missing or fails
     * @return the value
     */
    public String stringValue(final String name, final String fallback) {
        final Supplier<String> gauge = this.stringGauges.get(name);
        if (gauge == null) {
            return fallback;
        }
        try {
            final String value = gauge.get();
            return value == null ? fallback : value;
        } catch (final Throwable ignored) {
            return fallback;
        }
    }

    /**
     * Captures every counter and gauge.
     *
     * @return an immutable snapshot
     */
    public MetricsSnapshot snapshot() {
        final Map<String, Long> numbers = new TreeMap<>();
        for (final Map.Entry<String, LongAdder> entry : this.counters.entrySet()) {
            numbers.put(entry.getKey(), entry.getValue().sum());
        }
        for (final Map.Entry<String, LongSupplier> entry : this.gauges.entrySet()) {
            try {
                numbers.put(entry.getKey(), entry.getValue().getAsLong());
            } catch (final Throwable ignored) {
                numbers.put(entry.getKey(), 0L);
            }
        }
        final Map<String, String> strings = new TreeMap<>();
        for (final Map.Entry<String, Supplier<String>> entry : this.stringGauges.entrySet()) {
            try {
                final String value = entry.getValue().get();
                if (value != null) {
                    strings.put(entry.getKey(), value);
                }
            } catch (final Throwable ignored) {
                // A broken gauge is simply absent from the snapshot.
            }
        }
        return new MetricsSnapshot(Collections.unmodifiableMap(numbers), Collections.unmodifiableMap(strings));
    }
}
