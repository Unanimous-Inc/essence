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
package dev.essence.core.statusapi;

import java.util.ArrayList;
import java.util.List;

/**
 * A fixed-capacity ring buffer of TPS samples: new samples replace the oldest once the buffer is full, and a reader
 * receives them oldest first.
 */
final class Sparkline {

    private double[] buffer;
    private int next;
    private int size;

    /**
     * Creates an empty buffer.
     *
     * @param capacity how many samples to keep; a value below one is treated as one
     */
    Sparkline(final int capacity) {
        this.buffer = new double[Math.max(1, capacity)];
    }

    /**
     * Adds one sample, dropping the oldest when the buffer is full.
     *
     * @param tps the ticks per second to keep
     */
    synchronized void record(final double tps) {
        this.buffer[this.next] = tps;
        this.next = (this.next + 1) % this.buffer.length;
        if (this.size < this.buffer.length) {
            this.size++;
        }
    }

    /**
     * The samples currently kept, oldest first.
     *
     * @return a copy of the kept samples
     */
    synchronized List<Double> samples() {
        final List<Double> out = new ArrayList<>(this.size);
        final int start = (this.next - this.size + this.buffer.length) % this.buffer.length;
        for (int i = 0; i < this.size; i++) {
            out.add(this.buffer[(start + i) % this.buffer.length]);
        }
        return out;
    }

    /**
     * How many samples the buffer holds before dropping the oldest.
     *
     * @return the capacity
     */
    synchronized int capacity() {
        return this.buffer.length;
    }

    /**
     * Changes the capacity, keeping the newest samples that still fit.
     *
     * @param newCapacity the new capacity; a value below one is treated as one
     */
    synchronized void setCapacity(final int newCapacity) {
        final int wanted = Math.max(1, newCapacity);
        if (wanted == this.buffer.length) {
            return;
        }
        final List<Double> kept = this.samples();
        final List<Double> tail = kept.size() <= wanted ? kept : kept.subList(kept.size() - wanted, kept.size());
        this.buffer = new double[wanted];
        this.next = 0;
        this.size = 0;
        for (final Double sample : tail) {
            this.record(sample);
        }
    }
}
