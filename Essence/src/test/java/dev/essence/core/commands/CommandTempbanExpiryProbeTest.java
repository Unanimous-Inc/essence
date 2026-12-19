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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Probe: what expiry does {@code /tempban <player> 999999999mo} store? The duration parser clamps years with
 * {@code Math.min(years, maxYears)} but adds months, weeks, days and hours raw, so an extreme month count either
 * saturates, wraps into the past, or throws. This case records which, and nothing else.
 */
public class CommandTempbanExpiryProbeTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("tempbanProbeWorld");
        server.addPlayer("tempbanProbeTarget");
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void recordTheStoredExpiryOfAnExtremeMonthSpan() throws Exception {
        final long before = System.currentTimeMillis();
        final Commandtempban tempban = new Commandtempban();
        tempban.setEssence(ess);
        String outcome;
        try {
            tempban.run(server, new CommandSource(ess, server.getConsoleSender()), "tempban",
                    new String[]{"tempbanProbeTarget", "999999999mo"});
            outcome = "accepted";
        } catch (final Exception refused) {
            outcome = refused.getClass().getName() + ": " + refused.getMessage();
        }

        final BanEntry entry = server.getBanList(BanList.Type.NAME).getBanEntry("tempbanProbeTarget");
        final Date expiry = entry == null ? null : entry.getExpiration();
        final long tenYears = before + 10L * 365L * 24L * 60L * 60L * 1000L;
        fail("PROBE outcome=" + outcome
                + " banEntry=" + (entry == null ? "none" : "present")
                + " expiry=" + (expiry == null ? "none" : String.valueOf(expiry.getTime()))
                + " expiryInPast=" + (expiry != null && expiry.getTime() < before)
                + " beyondTenYears=" + (expiry != null && expiry.getTime() > tenYears)
                + " nowFloor=" + before + " tenYearLine=" + tenYears);
    }
}
