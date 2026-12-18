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
package dev.essence.core.monitoring;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the hourly ceiling: twenty events per window, the rest dropped and counted, the count reported once when the
 * window ends and the window starting again afterwards.
 *
 * <p>The clock is passed in, so the hour is moved by the test rather than waited for.</p>
 */
public class CrashBudgetTest {

    private static final long WINDOW_START = 1_700_000_000_000L;
    private static final long ONE_HOUR = 60L * 60L * 1000L;

    @Test
    public void twentyEventsPassAndEveryOneAfterIsDroppedAndCounted() {
        final CrashBudget budget = new CrashBudget(WINDOW_START);

        for (int event = 1; event <= CrashBudget.EVENTS_PER_WINDOW; event++) {
            assertTrue(budget.take(), "event " + event + " of the hourly budget was dropped");
        }
        assertFalse(budget.take(), "an event past the hourly budget was allowed through");
        assertFalse(budget.take(), "an event past the hourly budget was allowed through");
        assertEquals(2, budget.dropped(), "the events dropped past the budget were not counted");
    }

    @Test
    public void theWindowEndsAfterAnHourAndReportsWhatItDropped() {
        final CrashBudget budget = new CrashBudget(WINDOW_START);
        for (int event = 0; event <= CrashBudget.EVENTS_PER_WINDOW + 2; event++) {
            budget.take();
        }

        assertEquals(0, budget.roll(WINDOW_START + ONE_HOUR - 1L), "the window ended before the hour was up");
        assertEquals(3, budget.roll(WINDOW_START + ONE_HOUR),
                "the window did not report the events it dropped when the hour was up");
        assertEquals(0, budget.dropped(), "the drop count carried over into the new window");
        assertTrue(budget.take(), "the new window dropped its first event");
        assertEquals(0, budget.roll(WINDOW_START + ONE_HOUR), "the same window ended twice");
    }

    @Test
    public void aResetStartsAFreshWindow() {
        final CrashBudget budget = new CrashBudget(WINDOW_START);
        for (int event = 0; event <= CrashBudget.EVENTS_PER_WINDOW; event++) {
            budget.take();
        }
        assertEquals(1, budget.dropped(), "the event past the budget was not dropped");

        budget.reset(WINDOW_START + 1L);

        assertEquals(0, budget.dropped(), "a reset left the drop count standing");
        assertTrue(budget.take(), "a reset window dropped its first event");
    }
}
