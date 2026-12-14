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

import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins how {@code /tempban}, {@code /tempbanip} and {@code /togglejail} split a duration from its reason.
 *
 * <p>{@code DateUtil} accepts a duration followed by a reason only when the duration ends in a unit letter, so a bare
 * number of seconds with a reason ("60 griefing") is recovered by retrying on the first word. That retry is why
 * "5 apples" is read here as 5 seconds with the reason "apples" even though the parser itself rejects it.
 */
public class CommandDateArgumentTest {

    @Test
    public void keepsTheWholeArgumentWhenItParses() throws Exception {
        assertEquals("1d", EssenceCommand.resolveDateArgument("1d"));
        assertEquals("1d griefing", EssenceCommand.resolveDateArgument("1d griefing"));
        assertEquals("1d 2h insulting staff", EssenceCommand.resolveDateArgument("1d 2h insulting staff"));
    }

    @Test
    public void retriesWithTheFirstWordForABareNumberOfSeconds() throws Exception {
        assertEquals("60", EssenceCommand.resolveDateArgument("60 griefing"));
        assertEquals("3600", EssenceCommand.resolveDateArgument("3600 afk at spawn"));
        assertEquals("5", EssenceCommand.resolveDateArgument("5 apples"));
    }

    @Test
    public void rejectsWhenTheFirstWordIsNotADuration() {
        final TranslatableException untimed = assertThrows(TranslatableException.class, () -> EssenceCommand.resolveDateArgument("griefing"));
        assertEquals("illegalDate", untimed.getTlKey());

        final TranslatableException prose = assertThrows(TranslatableException.class, () -> EssenceCommand.resolveDateArgument("spam 5m"));
        assertEquals("illegalDate", prose.getTlKey());

        final TranslatableException negative = assertThrows(TranslatableException.class, () -> EssenceCommand.resolveDateArgument("-1d griefing"));
        assertEquals("illegalDate", negative.getTlKey());
    }
}
