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
package dev.essence.core;

import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Pins how {@link Essence#getWorld(String)} reads a world argument: an all-digit argument is a world <em>index</em>, and
 * one that cannot be parsed or names no loaded world resolves to {@code null} instead of throwing, so callers reach
 * their own "invalid world" path.
 *
 * <p>The defect this covers: a digit string past {@link Integer#MAX_VALUE} used to reach {@code Integer.parseInt} and
 * throw {@code NumberFormatException} out of the lookup, which the command dispatcher reported as an internal error.</p>
 *
 * <p>One server and one plugin load for the class, as in {@code CommandtpposTest}: enabling Essence registers the whole
 * command and permission set, and repeating that per test method exhausts the test worker heap.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldLookupTest {

    private ServerMock server;
    private Essence ess;
    private World firstWorld;
    private World secondWorld;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.firstWorld = this.server.addSimpleWorld("lookupFirst");
        this.secondWorld = this.server.addSimpleWorld("lookupSecond");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void indexPastIntegerMaxValueResolvesToNothing() {
        assertNull(this.ess.getWorld("2147483648"));
    }

    @Test
    public void veryLongDigitArgumentResolvesToNothing() {
        assertNull(this.ess.getWorld("99999999999999999999"));
    }

    @Test
    public void indexAtIntegerMaxValueResolvesToNothing() {
        assertNull(this.ess.getWorld(String.valueOf(Integer.MAX_VALUE)));
    }

    @Test
    public void inRangeIndexResolvesToThatWorld() {
        assertEquals(this.firstWorld, this.ess.getWorld("0"));
        assertEquals(this.secondWorld, this.ess.getWorld("1"));
    }

    @Test
    public void indexPastTheLoadedWorldCountResolvesToNothing() {
        assertNull(this.ess.getWorld("2"));
    }

    @Test
    public void nameResolvesByItsName() {
        assertEquals(this.secondWorld, this.ess.getWorld("lookupSecond"));
    }

    @Test
    public void unknownNameResolvesToNothing() {
        assertNull(this.ess.getWorld("nowhere"));
    }
}
