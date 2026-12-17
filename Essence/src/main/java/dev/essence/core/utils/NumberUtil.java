package dev.essence.core.utils;

import dev.essence.core.commands.InvalidModifierException;
import dev.essence.legacy.api.IEssence;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.ParsePosition;
import java.util.Locale;

import static dev.essence.core.I18n.tlLiteral;

public final class NumberUtil {

    private static final BigDecimal THOUSAND = new BigDecimal(1000);
    private static final BigDecimal MILLION = new BigDecimal(1_000_000);
    private static final BigDecimal BILLION = new BigDecimal(1_000_000_000);
    private static final BigDecimal TRILLION = new BigDecimal(1_000_000_000_000L);

    private static final DecimalFormat twoDPlaces = new DecimalFormat("#,###.##");
    private static final DecimalFormat currencyFormat = new DecimalFormat("#0.00", DecimalFormatSymbols.getInstance(Locale.US));

    // This field is likely to be modified in dev.essence.core.Settings when loading currency format.
    // This ensures that we can supply a constant formatting.
    private static Locale PRETTY_LOCALE = Locale.US;
    private static NumberFormat PRETTY_FORMAT = NumberFormat.getInstance(PRETTY_LOCALE);

    static {
        twoDPlaces.setRoundingMode(RoundingMode.HALF_UP);
        currencyFormat.setRoundingMode(RoundingMode.FLOOR);

        PRETTY_FORMAT.setRoundingMode(RoundingMode.FLOOR);
        PRETTY_FORMAT.setGroupingUsed(true);
        PRETTY_FORMAT.setMinimumFractionDigits(2);
        PRETTY_FORMAT.setMaximumFractionDigits(2);
    }

    private NumberUtil() {
    }

    // this method should only be called by Essence
    public static void internalSetPrettyFormat(final NumberFormat prettyFormat) {
        PRETTY_FORMAT = prettyFormat;
    }

    public static String shortCurrency(final BigDecimal value, final IEssence ess) {
        if (ess.getSettings().isCurrencySymbolSuffixed()) {
            return formatAsCurrency(value) + ess.getSettings().getCurrencySymbol();
        }
        return ess.getSettings().getCurrencySymbol() + formatAsCurrency(value);
    }

    public static String formatDouble(final double value) {
        return twoDPlaces.format(value);
    }

    public static String formatAsCurrency(final BigDecimal value) {
        String str = currencyFormat.format(value);
        if (str.endsWith(".00")) {
            str = str.substring(0, str.length() - 3);
        }
        return str;
    }

    public static String formatAsPrettyCurrency(final BigDecimal value) {
        String str = PRETTY_FORMAT.format(value);
        if (str.endsWith(".00")) {
            str = str.substring(0, str.length() - 3);
        }
        return str;
    }

    /**
     * Note: this *can* return MiniMessage, make sure if this is sent to a player that it is wrapped in AdventureUtil#parsed.
     */
    public static String displayCurrency(final BigDecimal value, final IEssence ess) {
        return displayCurrency(value, ess, false);
    }

    /**
     * Note: this *can* return MiniMessage, make sure if this is sent to a player that it is wrapped in AdventureUtil#parsed.
     */
    public static String displayCurrencyExactly(final BigDecimal value, final IEssence ess) {
        return displayCurrency(value, ess, true);
    }

    private static String displayCurrency(final BigDecimal value, final IEssence ess, final boolean exact) {
        String currency = exact ? value.toPlainString() : formatAsPrettyCurrency(value);
        String sign = "";
        if (value.signum() < 0) {
            currency = currency.substring(1);
            sign = "-";
        }
        if (ess.getSettings().isCurrencySymbolSuffixed()) {
            return sign + tlLiteral("currency", currency, ess.getSettings().getCurrencySymbol());
        }
        return sign + tlLiteral("currency", ess.getSettings().getCurrencySymbol(), currency);
    }

    public static String sanitizeCurrencyString(final String input, final IEssence ess) {
        return input.replace(ess.getSettings().getCurrencySymbol(), "");
    }

    public static boolean isInt(final String sInt) {
        try {
            Integer.parseInt(sInt);
        } catch (final NumberFormatException e) {
            return false;
        }
        return true;
    }

    public static boolean isLong(final String sLong) {
        try {
            Long.parseLong(sLong);
        } catch (final NumberFormatException e) {
            return false;
        }
        return true;
    }

    public static boolean isPositiveInt(final String sInt) {
        if (!isInt(sInt)) {
            return false;
        }
        return Integer.parseInt(sInt) > 0;
    }

    /**
     * Whether the argument is the empty string or a run of decimal digits.
     * <p>
     * Nothing in Essence calls this. {@link #isInt(String)} is the helper the commands use, and the two
     * disagree in both directions, so a plugin that guards an amount with this one and then parses it
     * the way the plugin parses it gets a different answer from the one the plugin gives itself. The
     * empty string is the case that matters: the loop below examines no character and answers
     * {@code true}, while {@link Integer#parseInt(String)} refuses it, so {@link #isInt(String)}
     * answers {@code false}. A leading sign goes the other way: {@code isInt("-5")} is {@code true} and
     * {@code isNumeric("-5")} is {@code false}. A digit run wider than an {@code int} is accepted here
     * and refused there, and {@code null} fails with a {@link NullPointerException} here where
     * {@code isInt} answers {@code false}.
     * <pre>
     * input   isNumeric   isInt
     * ""      true        false
     * " "     false       false
     * "-5"    false       true
     * "+5"    false       true
     * "0"     true        true
     * "5k"    false       false
     * </pre>
     *
     * @param sNum the text to examine
     * @return {@code true} for the empty string and for any string of digits only
     * @deprecated unused inside Essence and not the same check as {@link #isInt(String)}, which is what
     *         the commands use; prefer {@link #isInt(String)}. Kept, with its behaviour unchanged, so a
     *         plugin already linked against it keeps working.
     */
    @Deprecated
    public static boolean isNumeric(final String sNum) {
        for (final char sChar : sNum.toCharArray()) {
            if (!Character.isDigit(sChar)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isHexadecimal(final String sNum) {
        try {
            Integer.parseInt(sNum, 16);
            return true;
        } catch (final NumberFormatException e) {
            return false;
        }
    }

    /**
     * Read an amount, keeping the prefix {@link NumberFormat#parse(String)} can read and dropping the rest.
     * <p>
     * Nothing in Essence calls this any more. The commands read an amount with
     * {@link #parseStringToBDecimalStrict(String, Locale)}, which runs the same parse and requires it to
     * reach the end of the argument, because a typo must be refused rather than re-read as a smaller
     * amount: {@code /bounty alex 1.2.3} used to post a bounty on {@code 1.2}. That prefix read is the
     * whole of what this overload does that the strict one does not, and it is the one thing a plugin
     * loses by moving over. Both are equally strict about everything before the number — an empty
     * argument and an unknown unit suffix are refused here too, because that check runs before the parse.
     * <pre>
     * input            this method                 parseStringToBDecimalStrict
     * "1.2.3"          1.2                         ParseException
     * "10,000,000.5"   10000000.5                  10000000.5
     * "5abc"           InvalidModifierException   InvalidModifierException
     * ""               IllegalArgumentException   IllegalArgumentException
     * </pre>
     *
     * @param sArg   The raw amount argument.
     * @param locale The locale whose separators the argument is written in.
     * @return The amount, with any {@code k}/{@code m}/{@code b}/{@code t} suffix applied.
     * @deprecated unused inside Essence: it reads the prefix of a malformed amount instead of refusing it.
     *         Prefer {@link #parseStringToBDecimalStrict(String, Locale)}. Kept, with its behaviour
     *         unchanged, so a plugin already linked against it keeps working.
     */
    @Deprecated
    public static BigDecimal parseStringToBDecimal(final String sArg, final Locale locale) throws ParseException, InvalidModifierException {
        return parseStringToBDecimal(sArg, locale, false);
    }

    /**
     * Read an amount that has to be the whole argument rather than the prefix of one.
     * <p>
     * {@link #parseStringToBDecimal(String, Locale)} uses {@link NumberFormat#parse(String)}, which
     * stops at the first character it cannot read and returns what it has: {@code 1.2.3} comes back as
     * {@code 1.2} and the rest of the argument is dropped. A typo must be refused, not re-read as a
     * smaller amount, so this runs the same parse and requires it to reach the end of the argument.
     * The lenient form is untouched, so any caller that wants the old reading keeps it.
     *
     * @param sArg   The raw amount argument.
     * @param locale The locale whose separators the argument is written in.
     * @return The amount, with any {@code k}/{@code m}/{@code b}/{@code t} suffix applied.
     * @throws ParseException           If the argument is not a number, or not the whole argument.
     * @throws InvalidModifierException If it ends in a suffix other than those four.
     */
    public static BigDecimal parseStringToBDecimalStrict(final String sArg, final Locale locale) throws ParseException, InvalidModifierException {
        return parseStringToBDecimal(sArg, locale, true);
    }

    private static BigDecimal parseStringToBDecimal(final String sArg, final Locale locale, final boolean wholeArgument) throws ParseException, InvalidModifierException {
        if (sArg.isEmpty()) {
            throw new IllegalArgumentException();
        }

        final String sanitizedString = sArg.replaceAll("[^0-9.,]", "");
        BigDecimal multiplier = null;

        switch (sArg.replace(sanitizedString, "").toUpperCase()) {
            case "": {
                break;
            }
            case "K": {
                multiplier = THOUSAND;
                break;
            }
            case "M": {
                multiplier = MILLION;
                break;
            }
            case "B": {
                multiplier = BILLION;
                break;
            }
            case "T": {
                multiplier = TRILLION;
                break;
            }
            default:
                throw new InvalidModifierException();
        }

        final NumberFormat format = NumberFormat.getInstance(locale);
        final ParsePosition position = new ParsePosition(0);
        final Number parsed = format.parse(sanitizedString, position);
        if (parsed == null) {
            throw new ParseException("No number in: " + sArg, Math.max(position.getErrorIndex(), 0));
        }
        if (wholeArgument && position.getIndex() != sanitizedString.length()) {
            throw new ParseException("Trailing characters after the amount: " + sArg, position.getIndex());
        }
        BigDecimal amount = new BigDecimal(parsed.toString());

        if (multiplier != null) {
            amount = amount.multiply(multiplier);
        }
        return amount;
    }

    /**
     * Read an amount in the utility's default locale, the way
     * {@link #parseStringToBDecimal(String, Locale)} does.
     *
     * @param sArg The raw amount argument.
     * @return The amount, with any {@code k}/{@code m}/{@code b}/{@code t} suffix applied.
     * @deprecated unused inside Essence and lenient about trailing characters; prefer
     *         {@link #parseStringToBDecimalStrict(String)}, which refuses {@code 1.2.3} instead of reading
     *         it as {@code 1.2}. Kept, with its behaviour unchanged, so a plugin already linked against it
     *         keeps working.
     */
    @Deprecated
    public static BigDecimal parseStringToBDecimal(final String sArg) throws ParseException, InvalidModifierException {
        return parseStringToBDecimal(sArg, PRETTY_LOCALE);
    }

    public static BigDecimal parseStringToBDecimalStrict(final String sArg) throws ParseException, InvalidModifierException {
        return parseStringToBDecimal(sArg, PRETTY_LOCALE, true);
    }

    /**
     * Backport from Guava.
     */
    public static int constrainToRange(int value, int min, int max) {
        return Math.min(Math.max(value, min), max);
    }
}
