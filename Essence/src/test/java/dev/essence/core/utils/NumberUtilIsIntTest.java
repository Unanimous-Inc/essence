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

import dev.essence.core.commands.InvalidModifierException;
import org.junit.jupiter.api.Test;

import java.text.ParseException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins {@link NumberUtil#isInt(String)}, the gate a command passes a raw argument through before it decides between the
 * usage line and the parse attempt.
 *
 * <p>{@code CommandSource} itself does no argument parsing; the helpers that turn typed text into a value are in
 * {@code dev.essence.core.utils}, and {@code isInt} carries more of that work than any of them: 43 call sites in the
 * core plugin, spread over command bodies, item and kit parsing and user lookup. Its shape is always the same — the
 * command asks whether the argument is a number, then hands the same string to {@link Integer#parseInt(String)} when it
 * is ({@code Commandwarp:52} lists warps instead of warping when the first argument is numeric,
 * {@code Commandtime:51} appends {@code "t"} only when it is not, {@code Commandsetwarp:28} refuses a numeric warp
 * name, {@code Commandmore:36} refuses a non-positive amount). So its contract is exactly the contract of
 * {@code Integer.parseInt}: no trimming, no unit suffix, no sign filter, the machine int range and nothing wider, and a
 * false answer instead of a throw for input the parse rejects.
 *
 * <p>Each assertion names the rewrite that would turn it red, because a case that can only fail when the method is
 * deleted does not pin anything. The whitespace cases are the ones the commands depend on most quietly: a name is
 * checked against this gate, so teaching it to trim would start refusing names that are legal today.
 */
public class NumberUtilIsIntTest {

    @Test
    public void testEmptyAndBlankAreRejected() {
        assertFalse(NumberUtil.isInt(""),
                "empty input is not a number; the digit-loop form of this check (isNumeric) answers true for it");
        assertFalse(NumberUtil.isInt(" "), "a lone space is not a number");
        assertFalse(NumberUtil.isInt("\t"), "a lone tab is not a number");
        assertFalse(NumberUtil.isInt("\n"), "a lone newline is not a number");
        assertFalse(NumberUtil.isInt(" + "), "whitespace around a bare sign is not a number");
    }

    @Test
    public void testWhitespaceIsNotTrimmed() {
        assertTrue(NumberUtil.isInt("5"), "the bare value is the form that parses");
        assertFalse(NumberUtil.isInt(" 5"),
                "a leading space is not trimmed before the parse; adding .trim() is the change that turns this true");
        assertFalse(NumberUtil.isInt("5 "),
                "a trailing space is not trimmed either, so a pasted argument is rejected rather than read");
        assertFalse(NumberUtil.isInt("\t5"), "a leading tab is not trimmed");
        assertFalse(NumberUtil.isInt("5\n"), "a trailing newline is not trimmed");
    }

    @Test
    public void testSignAndLeadingZerosAreLeftToParseInt() {
        assertTrue(NumberUtil.isInt("+5"), "Integer.parseInt accepts a leading plus, and this gate inherits that");
        assertTrue(NumberUtil.isInt("-5"),
                "negatives pass this gate; isPositiveInt is the helper that rejects them, so a command guarding only"
                        + " with isInt accepts a negative amount");
        assertTrue(NumberUtil.isInt("0"), "zero is a number, so this gate alone never rejects an empty amount");
        assertTrue(NumberUtil.isInt("-0"), "minus zero parses to zero and is accepted");
        assertTrue(NumberUtil.isInt("007"),
                "leading zeros parse, so rejecting them would take a canonical-form check this helper does not have");
        assertFalse(NumberUtil.isInt("-"), "a bare minus is not a number");
        assertFalse(NumberUtil.isInt("+"), "a bare plus is not a number");
        assertFalse(NumberUtil.isInt("5-"), "a trailing sign is not a number");
    }

    @Test
    public void testRangeIsExactlyTheIntRange() {
        assertTrue(NumberUtil.isInt("2147483647"), "Integer.MAX_VALUE is the last accepted value");
        assertFalse(NumberUtil.isInt("2147483648"),
                "one past Integer.MAX_VALUE is rejected; widening the parse to Long.parseLong answers true and every"
                        + " call site that follows with Integer.parseInt then throws instead of showing usage");
        assertTrue(NumberUtil.isInt("-2147483648"), "Integer.MIN_VALUE is accepted");
        assertFalse(NumberUtil.isInt("-2147483649"), "one past Integer.MIN_VALUE is rejected");
        assertTrue(NumberUtil.isLong("2147483648"), "isLong, not isInt, is the helper that holds values past int range");
    }

    @Test
    public void testUnitSuffixesAndDecimalsAreRejected() {
        assertFalse(NumberUtil.isInt("5k"), "this helper reads no unit suffix");
        assertFalse(NumberUtil.isInt("5K"), "the suffix is not accepted in either case");
        assertFalse(NumberUtil.isInt("1M"), "the million suffix is rejected here");
        assertFalse(NumberUtil.isInt("2b"), "the billion suffix is rejected here");
        assertFalse(NumberUtil.isInt("1t"), "the trillion suffix is rejected here");
        assertFalse(NumberUtil.isInt("5t"),
                "a tick suffix is rejected, which is what lets /time tell '5t' from a bare tick count and append its"
                        + " own 't' to the bare form only");
        assertFalse(NumberUtil.isInt("1.5"), "a decimal is not an int");
        assertFalse(NumberUtil.isInt("1e3"), "scientific notation is not an int");
    }

    @Test
    public void testTheSuffixAwareSiblingIsADifferentHelper() throws ParseException, InvalidModifierException {
        assertEquals("5000", NumberUtil.parseStringToBDecimal("5k").toString(),
                "parseStringToBDecimal is the helper that takes a unit suffix; teaching isInt the same suffixes would"
                        + " move every amount that reaches a command as '5k' onto the integer path");
    }

    @Test
    public void testNullAnswersFalse() {
        assertFalse(NumberUtil.isInt(null),
                "null answers false rather than throwing, because Integer.parseInt rejects null with the exception"
                        + " this guards; a null guard that answered true instead would hand an absent argument to the"
                        + " parse attempt");
    }

    @Test
    public void testNonAsciiDigitsParse() {
        final String arabicIndicFive = Character.toString((char) 0x0665);
        assertTrue(NumberUtil.isInt(arabicIndicFive),
                "Integer.parseInt reads any decimal digit Character.digit knows, so the Arabic-Indic five is accepted;"
                        + " a rewrite to a [0-9]+ check would reject it");
    }
}
