package dev.essence.core.utils;

import dev.essence.core.commands.InvalidModifierException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.text.ParseException;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class NumberUtilTest {

    @Test
    public void testStringParseBDecimal() throws ParseException, InvalidModifierException {

        final BigDecimal decimal = NumberUtil.parseStringToBDecimal("10,000,000.5");
        assertEquals("10000000.5", decimal.toString());

        final BigDecimal decimal2 = NumberUtil.parseStringToBDecimal("10.000.000,5");
        assertNotEquals("10000000.5", decimal2.toString());

        final BigDecimal decimal3 = NumberUtil.parseStringToBDecimal("10000000,5");
        assertNotEquals("10000000.5", decimal3.toString());

        final BigDecimal decimal4 = NumberUtil.parseStringToBDecimal("10000000.5");
        assertEquals("10000000.5", decimal4.toString());

        final BigDecimal decimal5 = NumberUtil.parseStringToBDecimal("10000000.50000");
        assertEquals("10000000.5", decimal5.toString());

        final BigDecimal decimal6 = NumberUtil.parseStringToBDecimal(".50000");
        assertEquals("0.5", decimal6.toString());

        final BigDecimal decimal7 = NumberUtil.parseStringToBDecimal("00000.50000");
        assertEquals("0.5", decimal7.toString());

        final BigDecimal decimal8 = NumberUtil.parseStringToBDecimal(",50000");
        assertEquals("50000", decimal8.toString());

        assertThrows(InvalidModifierException.class, ()-> NumberUtil.parseStringToBDecimal("abc"));

        assertThrows(IllegalArgumentException.class, ()-> NumberUtil.parseStringToBDecimal(""));

        assertThrows(ParseException.class, ()-> NumberUtil.parseStringToBDecimal("M"));
    }

    @Test
    public void testStringParseBDecimalLocale() throws ParseException, InvalidModifierException {

        final Locale locale = Locale.GERMANY;

        final BigDecimal decimal = NumberUtil.parseStringToBDecimal("10,000,000.5", locale);
        assertNotEquals("10000000.5", decimal.toString());

        final BigDecimal decimal2 = NumberUtil.parseStringToBDecimal("10.000.000,5", locale);
        assertEquals("10000000.5", decimal2.toString());

        final BigDecimal decimal3 = NumberUtil.parseStringToBDecimal("10000000,5", locale);
        assertEquals("10000000.5", decimal3.toString());

        final BigDecimal decimal4 = NumberUtil.parseStringToBDecimal("10000000.5", locale);
        assertNotEquals("10000000.5", decimal4.toString());

        final BigDecimal decimal5 = NumberUtil.parseStringToBDecimal(",5", locale);
        assertEquals("0.5", decimal5.toString());

        final BigDecimal decimal6 = NumberUtil.parseStringToBDecimal(".50000", locale);
        assertEquals("50000", decimal6.toString());
    }

    @Test
    public void testTheLenientReadKeepsThePrefixTheStrictReadRefuses() throws ParseException, InvalidModifierException {
        assertEquals("1.2", NumberUtil.parseStringToBDecimal("1.2.3").toString(),
                "the deprecated overload hands the argument to NumberFormat#parse, which stops at the second '.' and"
                        + " returns what it read; adding the whole-argument requirement to that overload would turn"
                        + " this into a ParseException");
        assertThrows(ParseException.class, () -> NumberUtil.parseStringToBDecimalStrict("1.2.3"),
                "the strict overload requires position.getIndex() to reach sanitizedString.length(), so the same"
                        + " argument is refused; dropping that comparison is the rewrite that makes this assertion red");
    }

    @Test
    public void testBothReadsAgreeOnAWholeArgument() throws ParseException, InvalidModifierException {
        assertEquals("10000000.5", NumberUtil.parseStringToBDecimal("10,000,000.5").toString(),
                "a well-formed amount is read the same way by the deprecated overload");
        assertEquals("10000000.5", NumberUtil.parseStringToBDecimalStrict("10,000,000.5").toString(),
                "and by the strict one, which accepts the argument only because the parse consumes all of it; a"
                        + " mismatch between the two here would mean the strict form changed the amount, not the"
                        + " refusal of a typo");
    }

    @Test
    public void testBothReadsRefuseWhatComesBeforeTheNumber() {
        assertThrows(InvalidModifierException.class, () -> NumberUtil.parseStringToBDecimal("5abc"),
                "the unit-suffix switch runs before either parse, so the deprecated overload refuses '5abc' rather"
                        + " than reading 5; moving that switch after the parse would turn this red");
        assertThrows(InvalidModifierException.class, () -> NumberUtil.parseStringToBDecimalStrict("5abc"),
                "the strict overload refuses it through the same switch, which is why leniency here is only about"
                        + " characters after a readable number");
        assertThrows(IllegalArgumentException.class, () -> NumberUtil.parseStringToBDecimal(""),
                "the empty argument is rejected before the parse in both forms, so this is not one of the"
                        + " differences; guarding it ahead of that check would make both reads answer differently");
        assertThrows(IllegalArgumentException.class, () -> NumberUtil.parseStringToBDecimalStrict(""),
                "the strict overload carries the same empty-argument check");
    }
}
