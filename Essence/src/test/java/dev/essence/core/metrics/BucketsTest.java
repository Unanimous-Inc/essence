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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class BucketsTest {

    @Test
    public void boundariesMapToTheirStableLabels() {
        assertEquals("0", Buckets.bucket(0));
        assertEquals("1", Buckets.bucket(1));
        assertEquals("2-5", Buckets.bucket(2));
        assertEquals("2-5", Buckets.bucket(5));
        assertEquals("6-10", Buckets.bucket(6));
        assertEquals("6-10", Buckets.bucket(10));
        assertEquals("11-25", Buckets.bucket(25));
        assertEquals("26-50", Buckets.bucket(26));
        assertEquals("51-100", Buckets.bucket(100));
        assertEquals("101-250", Buckets.bucket(101));
        assertEquals("251-500", Buckets.bucket(500));
        assertEquals("501-1000", Buckets.bucket(501));
        assertEquals("501-1000", Buckets.bucket(1000));
        assertEquals("1001-5000", Buckets.bucket(5000));
        assertEquals("5000+", Buckets.bucket(5001));
    }

    @Test
    public void negativesAndExtremesAreStable() {
        assertEquals("negative", Buckets.bucket(-1));
        assertEquals("negative", Buckets.bucket(Long.MIN_VALUE));
        assertEquals("5000+", Buckets.bucket(Long.MAX_VALUE));
    }

    @Test
    public void labelsNeverChangeOrder() {
        assertArrayEquals(new String[]{"0", "1", "2-5", "6-10", "11-25", "26-50", "51-100", "101-250",
            "251-500", "501-1000", "1001-5000", "5000+", "negative"
        }, Buckets.labels());
    }

    @Test
    public void tpsBandsUseTheDocumentedEdges() {
        assertEquals("<15", Buckets.tpsBand(14.99));
        assertEquals("15-18", Buckets.tpsBand(15.0));
        assertEquals("15-18", Buckets.tpsBand(17.99));
        assertEquals("18-19.5", Buckets.tpsBand(18.0));
        assertEquals("18-19.5", Buckets.tpsBand(19.49));
        assertEquals("19.5+", Buckets.tpsBand(19.5));
        assertEquals("19.5+", Buckets.tpsBand(20.0));
        assertEquals("unknown", Buckets.tpsBand(Double.NaN));
        assertEquals("unknown", Buckets.tpsBand(-1.0));
    }
}
