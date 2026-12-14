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

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MetricsRegistryTest {

    @Test
    public void concurrentIncrementsAreNotLost() throws InterruptedException {
        final MetricsRegistry registry = new MetricsRegistry();
        final int threads = 8;
        final int perThread = 5000;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final CountDownLatch done = new CountDownLatch(threads);
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    for (int j = 0; j < perThread; j++) {
                        registry.increment("test.counter");
                    }
                } catch (final InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(30, TimeUnit.SECONDS));
        pool.shutdownNow();
        assertEquals(threads * perThread, registry.counter("test.counter"));
    }

    @Test
    public void snapshotsAreImmutableCopies() {
        final MetricsRegistry registry = new MetricsRegistry();
        registry.increment("a");
        registry.setGauge("g", () -> 7L);
        registry.setStringGauge("s", () -> "enabled");

        final MetricsSnapshot snapshot = registry.snapshot();
        registry.increment("a");
        registry.setGauge("g", () -> 9L);

        assertEquals(1L, snapshot.getNumbers().get("a"));
        assertEquals(7L, snapshot.getNumbers().get("g"));
        assertEquals("enabled", snapshot.getStrings().get("s"));
        assertEquals(2L, registry.value("a"));
        assertEquals(9L, registry.value("g"));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.getNumbers().put("x", 1L));
        assertThrows(UnsupportedOperationException.class, () -> snapshot.getStrings().put("x", "y"));
    }

    @Test
    public void brokenGaugesNeverThrow() {
        final MetricsRegistry registry = new MetricsRegistry();
        registry.setGauge("bad", () -> {
            throw new IllegalStateException("boom");
        });
        registry.setStringGauge("badString", () -> {
            throw new IllegalStateException("boom");
        });

        assertEquals(0L, registry.value("bad"));
        assertEquals("fallback", registry.stringValue("badString", "fallback"));
        final Map<String, Long> numbers = registry.snapshot().getNumbers();
        assertEquals(0L, numbers.get("bad"));
        assertEquals(0, registry.snapshot().getStrings().size());
    }

    @Test
    public void countersWinOverGaugesWithTheSameName() {
        final MetricsRegistry registry = new MetricsRegistry();
        registry.setGauge("same", () -> 100L);
        registry.add("same", 3L);
        assertEquals(3L, registry.value("same"));
    }
}
