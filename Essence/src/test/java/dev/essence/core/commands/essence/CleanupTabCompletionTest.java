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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence cleanup} completes its first argument in the unit the command reads it in.
 *
 * <p>{@code run} parses {@code args[0]} as days - {@code final long daysArg = Long.parseLong(args[0]);} feeding
 * {@code daysArg * 24L * 60L * 60L * 1000L} - while the completion offered {@code COMMON_DURATIONS}, the
 * second-scale list ({@code 1, 60, 600, 3600, 86400}). Every one of those is accepted, so nothing is refused; the
 * completion simply teaches numbers that mean 60, 600, 3600 and 86,400 days to anyone who copies one.</p>
 */
public class CleanupTabCompletionTest {

    private ServerMock server;
    private Essence ess;
    private CleanupCommand cleanup;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.cleanup = new CleanupCommand();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void theFirstArgumentIsCompletedInDays() {
        final PlayerMock player = this.server.addPlayer("cleaner");
        final List<String> offered = this.cleanup.tabComplete(new CommandSource(this.ess, player), "cleanup",
                new String[]{""});

        assertFalse(offered.isEmpty(),
                "the <days> argument is completed with nothing at all, so the operator has no list to read");
        for (final String value : offered) {
            final long days;
            try {
                days = Long.parseLong(value);
            } catch (final NumberFormatException notANumber) {
                throw new AssertionError("the completion offers '" + value + "' for the <days> argument, and run only"
                        + " accepts a whole number there (CleanupCommand:31, NumberUtil.isInt). Offered: " + offered,
                        notANumber);
            }
            assertTrue(days >= 1 && days <= 365,
                    "the completion offers " + days + " for a <days> argument that run multiplies by 24 hours and 60"
                            + " minutes and 60 seconds (CleanupCommand:78), so it means " + days + " days: a list built"
                            + " from second-scale durations teaches numbers no operator means. Offered: " + offered);
        }
        assertTrue(offered.contains("30"),
                "the day-scale list does not offer 30, so the completion lost the value an operator most often wants."
                        + " Offered: " + offered);
    }
}
