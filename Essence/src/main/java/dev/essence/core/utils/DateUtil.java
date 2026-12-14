package dev.essence.core.utils;

import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;

import java.text.DateFormat;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.essence.core.I18n.tlLiteral;

public final class DateUtil {
    private static final String durationGroups = "(?:([0-9]+)\\s*y[a-z]*[,\\s]*)?" + "(?:([0-9]+)\\s*mo[a-z]*[,\\s]*)?" + "(?:([0-9]+)\\s*w[a-z]*[,\\s]*)?" + "(?:([0-9]+)\\s*d[a-z]*[,\\s]*)?" + "(?:([0-9]+)\\s*h[a-z]*[,\\s]*)?" + "(?:([0-9]+)\\s*m[a-z]*[,\\s]*)?" + "(?:([0-9]+)\\s*(?:s[a-z]*)?)?";
    private static final Pattern timePattern = Pattern.compile(durationGroups, Pattern.CASE_INSENSITIVE);
    /**
     * Matches the whole argument: {@code parseDateDiff} is handed the duration and reason together
     * ({@code /tempban player 1d griefing}), so a trailing reason is allowed after a component that ends in a unit
     * letter, while a bare number followed by prose ({@code 5 apples}) or a continuation that starts with a digit
     * ({@code 5m 2d}) is a mistake rather than something to guess at.
     */
    private static final Pattern fullTimePattern = Pattern.compile("\\s*" + durationGroups + "(?:(?<=[a-z])\\s+(?!\\d).*)?", Pattern.CASE_INSENSITIVE);
    private static final int maxYears = 100000;

    private DateUtil() {
    }

    public static String removeTimePattern(final String input) {
        return timePattern.matcher(input).replaceFirst("").trim();
    }

    public static long parseDateDiff(String time, boolean future) throws Exception {
        return parseDateDiff(time, future, false);
    }

    public static long parseDateDiff(String time, boolean future, boolean emptyEpoch) throws Exception {
        final Matcher m = fullTimePattern.matcher(time);
        if (!m.matches()) {
            throw new TranslatableException("illegalDate");
        }
        boolean found = false;
        for (int i = 1; i <= m.groupCount(); i++) {
            if (m.group(i) != null && !m.group(i).isEmpty()) {
                found = true;
                break;
            }
        }
        if (!found) {
            throw new TranslatableException("illegalDate");
        }
        final int years = parseAmount(m, 1);
        final int months = parseAmount(m, 2);
        final int weeks = parseAmount(m, 3);
        final int days = parseAmount(m, 4);
        final int hours = parseAmount(m, 5);
        final int minutes = parseAmount(m, 6);
        final int seconds = parseAmount(m, 7);
        final Calendar c = new GregorianCalendar();

        if (emptyEpoch) {
            c.setTimeInMillis(0);
        }

        if (years > 0) {
            c.add(Calendar.YEAR, Math.min(years, maxYears) * (future ? 1 : -1));
        }
        if (months > 0) {
            c.add(Calendar.MONTH, months * (future ? 1 : -1));
        }
        if (weeks > 0) {
            c.add(Calendar.WEEK_OF_YEAR, weeks * (future ? 1 : -1));
        }
        if (days > 0) {
            c.add(Calendar.DAY_OF_MONTH, days * (future ? 1 : -1));
        }
        if (hours > 0) {
            c.add(Calendar.HOUR_OF_DAY, hours * (future ? 1 : -1));
        }
        if (minutes > 0) {
            c.add(Calendar.MINUTE, minutes * (future ? 1 : -1));
        }
        if (seconds > 0) {
            c.add(Calendar.SECOND, seconds * (future ? 1 : -1));
        }
        final Calendar max = new GregorianCalendar();
        max.add(Calendar.YEAR, 10);
        if (c.after(max)) {
            return max.getTimeInMillis();
        }
        return c.getTimeInMillis();
    }

    private static int parseAmount(final Matcher matcher, final int group) throws TranslatableException {
        final String value = matcher.group(group);
        if (value == null || value.isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(value);
        } catch (final NumberFormatException e) {
            throw new TranslatableException("illegalDate");
        }
    }

    static int dateDiff(final int type, final Calendar fromDate, final Calendar toDate, final boolean future) {
        final int year = Calendar.YEAR;

        final int fromYear = fromDate.get(year);
        final int toYear = toDate.get(year);
        if (Math.abs(fromYear - toYear) > maxYears) {
            toDate.set(year, fromYear +
                (future ? maxYears : -maxYears));
        }

        int diff = 0;
        long savedDate = fromDate.getTimeInMillis();
        while ((future && !fromDate.after(toDate)) || (!future && !fromDate.before(toDate))) {
            savedDate = fromDate.getTimeInMillis();
            fromDate.add(type, future ? 1 : -1);
            diff++;
        }
        diff--;
        fromDate.setTimeInMillis(savedDate);
        return diff;
    }

    public static String formatDateDiff(final long date) {
        final Calendar c = new GregorianCalendar();
        c.setTimeInMillis(date);
        final Calendar now = new GregorianCalendar();
        return DateUtil.formatDateDiff(now, c);
    }

    public static String formatDateDiff(final Calendar fromDate, final Calendar toDate) {
        boolean future = false;
        if (toDate.equals(fromDate)) {
            return tlLiteral("now");
        }
        if (toDate.after(fromDate)) {
            future = true;
        }
        // Temporary 50ms time buffer added to avoid display truncation due to code execution delays
        toDate.add(Calendar.MILLISECOND, future ? 50 : -50);
        final StringBuilder sb = new StringBuilder();
        final int[] types = new int[] {Calendar.YEAR, Calendar.MONTH, Calendar.DAY_OF_MONTH, Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND};
        final String[] names = new String[] {tlLiteral("year"), tlLiteral("years"), tlLiteral("month"), tlLiteral("months"), tlLiteral("day"), tlLiteral("days"), tlLiteral("hour"), tlLiteral("hours"), tlLiteral("minute"), tlLiteral("minutes"), tlLiteral("second"), tlLiteral("seconds")};
        int accuracy = 0;
        for (int i = 0; i < types.length; i++) {
            if (accuracy > 2) {
                break;
            }
            final int diff = dateDiff(types[i], fromDate, toDate, future);
            if (diff > 0) {
                accuracy++;
                sb.append(" ").append(diff).append(" ").append(names[i * 2 + (diff > 1 ? 1 : 0)]);
            }
        }
        // Preserve correctness in the original date object by removing the extra buffer time
        toDate.add(Calendar.MILLISECOND, future ? -50 : 50);
        if (sb.length() == 0) {
            return tlLiteral("now");
        }
        return sb.toString().trim();
    }

    public static String formatDate(final long date, final IEssence ess) {
        final GregorianCalendar gc = new GregorianCalendar();
        gc.setTimeInMillis(date);
        final DateFormat df = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.LONG, ess.getI18n().getCurrentLocale());
        return df.format(gc.getTime());
    }
}
