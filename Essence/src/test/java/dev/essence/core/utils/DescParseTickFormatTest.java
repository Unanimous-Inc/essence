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
package dev.essence.core.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class DescParseTickFormatTest {

    @Test
    public void testValid24HourTimes() {
        assertEquals(18000, DescParseTickFormat.parse("00:00"));
        assertEquals(18000, DescParseTickFormat.parse("0:00"));
        assertEquals(19500, DescParseTickFormat.parse("1:30"));
        assertEquals(3500, DescParseTickFormat.parse("9:30"));
        assertEquals(6000, DescParseTickFormat.parse("12:00"));
        assertEquals(12000, DescParseTickFormat.parse("18:00"));
        assertEquals(18000, DescParseTickFormat.parse("24:00"));
        assertEquals(18000, DescParseTickFormat.parse("2400"));
        assertEquals(6500, DescParseTickFormat.parse("1230"));
    }

    @Test
    public void testValid12HourTimes() {
        assertEquals(10000, DescParseTickFormat.parse("4pm"));
        assertEquals(6000, DescParseTickFormat.parse("12pm"));
        assertEquals(18000, DescParseTickFormat.parse("12am"));
        assertEquals(7000, DescParseTickFormat.parse("1pm"));
        assertEquals(17500, DescParseTickFormat.parse("11:30pm"));
        assertEquals(20500, DescParseTickFormat.parse("2:30am"));
    }

    @Test
    public void testNamedTimes() {
        assertEquals(0, DescParseTickFormat.parse("day"));
        assertEquals(6000, DescParseTickFormat.parse("noon"));
        assertEquals(12000, DescParseTickFormat.parse("dusk"));
        assertEquals(14000, DescParseTickFormat.parse("night"));
        assertEquals(18000, DescParseTickFormat.parse("midnight"));
        assertEquals(23000, DescParseTickFormat.parse("sunrise"));
    }

    @Test
    public void testTicksStillParse() {
        assertEquals(4000, DescParseTickFormat.parse("4000ticks"));
        assertEquals(4000, DescParseTickFormat.parse("4000t"));
    }

    @Test
    public void testOutOfRangeTimesAreRejected() {
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("25:00"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("12:99"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("13pm"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("24:01"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("0am"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("12:60pm"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("19:30pm"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("130"));
        assertThrows(NumberFormatException.class, () -> DescParseTickFormat.parse("930"));
    }
}
