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
import java.util.TreeMap;

/**
 * An immutable point-in-time view of a {@link MetricsRegistry}.
 *
 * <p>Every map exposed by this class is an unmodifiable copy, so a snapshot
 * can safely be handed to another thread or serialized.</p>
 */
public final class MetricsSnapshot {

    private final Map<String, Long> numbers;
    private final Map<String, String> strings;

    MetricsSnapshot(final Map<String, Long> numbers, final Map<String, String> strings) {
        this.numbers = Collections.unmodifiableMap(new TreeMap<>(numbers));
        this.strings = Collections.unmodifiableMap(new TreeMap<>(strings));
    }

    /**
     * The numeric values at capture time.
     *
     * @return an immutable, sorted map
     */
    public Map<String, Long> getNumbers() {
        return this.numbers;
    }

    /**
     * The closed-vocabulary string values at capture time.
     *
     * @return an immutable, sorted map
     */
    public Map<String, String> getStrings() {
        return this.strings;
    }

    /**
     * Renders the snapshot as sorted {@code key=value} lines.
     *
     * @return a human-readable dump
     */
    public String asText() {
        final StringBuilder builder = new StringBuilder();
        for (final Map.Entry<String, Long> entry : this.numbers.entrySet()) {
            builder.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        for (final Map.Entry<String, String> entry : this.strings.entrySet()) {
            builder.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        return builder.toString();
    }
}
