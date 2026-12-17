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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins {@link NumberUtil#isNumeric(String)} beside {@link NumberUtil#isInt(String)} on the same inputs, so the
 * difference between the deprecated helper and the one the plugin actually uses is recorded here rather than
 * rediscovered by a plugin author who picks the wrong one.
 *
 * <p>The two answer differently in both directions: {@code isNumeric} is a {@code Character.isDigit} loop, so it
 * accepts the empty string (no characters, nothing to reject) and refuses any sign; {@code isInt} is
 * {@code Integer.parseInt}, so it refuses the empty string and accepts a leading sign. Neither is going to change —
 * {@code isNumeric} is deprecated with its behaviour intact so a plugin linked against it keeps its answer — which
 * is exactly why each answer is written down.
 *
 * <p>Every assertion names the production line whose rewrite would turn it red. {@link NumberUtilIsIntTest} covers
 * {@code isInt} in depth on its own; this class exists only for the comparison.
 */
public class NumberUtilIsNumericTest {

    @Test
    public void testEmptyInputSplitsTheTwo() {
        assertTrue(NumberUtil.isNumeric(""),
                "the digit loop in isNumeric ('for (final char sChar : sNum.toCharArray())') has nothing to examine"
                        + " on zero characters and returns true; adding 'if (sNum.isEmpty()) return false;' above it"
                        + " is the rewrite that turns this red");
        assertFalse(NumberUtil.isInt(""),
                "the 'Integer.parseInt(sInt)' call in isInt throws NumberFormatException on the empty string, which"
                        + " its catch answers with false; a rewrite that special-cased empty input as zero would turn"
                        + " this red");
    }

    @Test
    public void testBlankInputIsRefusedByBoth() {
        assertFalse(NumberUtil.isNumeric(" "),
                "isNumeric asks Character.isDigit of the space and gets false; a rewrite that trimmed first would"
                        + " turn this true");
        assertFalse(NumberUtil.isInt(" "),
                "isInt's parse is handed the space untrimmed and rejects it; a rewrite adding '.trim()' would turn"
                        + " this true");
    }

    @Test
    public void testLeadingSignIsWhereIsNumericRefusesAndIsIntAccepts() {
        assertFalse(NumberUtil.isNumeric("-5"),
                "the '-' in isNumeric's loop is not a digit, so the loop returns false; a rewrite that skipped a"
                        + " leading sign would turn this true");
        assertTrue(NumberUtil.isInt("-5"),
                "Integer.parseInt reads '-5', so isInt answers true; a rewrite to a [0-9]+ check would turn this"
                        + " false and start refusing negative amounts everywhere the command gate accepts them");
        assertFalse(NumberUtil.isNumeric("+5"),
                "the '+' is not a digit either, so isNumeric refuses the explicit plus that parseInt accepts");
        assertTrue(NumberUtil.isInt("+5"),
                "Integer.parseInt accepts a leading plus, and isInt inherits that; the sign filter that would turn"
                        + " this false is the same one commands would notice as a new usage error");
    }

    @Test
    public void testZeroIsAcceptedByBoth() {
        assertTrue(NumberUtil.isNumeric("0"),
                "the digit loop accepts a zero digit, so isNumeric treats an argument meaning 'nothing' as a number");
        assertTrue(NumberUtil.isInt("0"),
                "Integer.parseInt reads zero, so isInt answers true as well; rejecting zero here is a positive-amount"
                        + " rule and belongs to isPositiveInt, not to this gate");
    }

    @Test
    public void testUnitSuffixIsRefusedByBoth() {
        assertFalse(NumberUtil.isNumeric("5k"),
                "the 'k' is not a digit, so isNumeric refuses a suffixed amount; a rewrite that stripped a unit suffix"
                        + " would turn this true");
        assertFalse(NumberUtil.isInt("5k"),
                "isInt refuses the suffix too, which is what sends '5k' to parseStringToBDecimal instead of the"
                        + " integer path; teaching isInt the suffixes would turn this true");
    }

    @Test
    public void testDigitRunWiderThanAnIntSplitsTheTwo() {
        assertTrue(NumberUtil.isNumeric("2147483648"),
                "one past Integer.MAX_VALUE is still all digits, so the isNumeric loop accepts it; only a range check"
                        + " added to the loop would turn this false");
        assertFalse(NumberUtil.isInt("2147483648"),
                "Integer.parseInt throws on the same text because it does not fit an int, so isInt answers false"
                        + " where isNumeric answers true; widening the parse to Long.parseLong would turn this true");
    }

    @Test
    public void testNullThrowsHereAndAnswersFalseThere() {
        assertThrows(NullPointerException.class, () -> NumberUtil.isNumeric(null),
                "'sNum.toCharArray()' in isNumeric dereferences the argument with no null check, so null throws;"
                        + " guarding it with 'sNum == null' is the rewrite that turns this red");
        assertFalse(NumberUtil.isInt(null),
                "Integer.parseInt rejects null with the NumberFormatException isInt catches, so isInt answers false"
                        + " for the same argument that throws out of isNumeric");
    }
}
