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

import dev.essence.core.I18n;
import dev.essence.core.ISettings;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.Locale;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins the duration grammar behind {@code /tempban}, {@code /tempbanip}, {@code /mute}, {@code /togglejail}
 * and {@code /mail} expiries, plus the display strings those commands broadcast.
 *
 * <p>Input that cannot be a duration is rejected with the {@code illegalDate} key rather than guessed at: a minus
 * sign, leading or trailing junk, fractions, out-of-order units and oversized numbers all fail. Two oddities are
 * still locked in and marked {@code pinned quirk} (a mutated argument calendar and a prefix-only
 * {@code removeTimePattern}), so a future change to them is a deliberate decision rather than an accidental
 * regression.
 */
public class DateUtilTest {

    private static final long TOLERANCE_MS = 2000L;
    private static final long SECOND_MS = 1000L;
    private static final long MINUTE_MS = 60L * SECOND_MS;
    private static final long HOUR_MS = 60L * MINUTE_MS;
    private static final long DAY_MS = 24L * HOUR_MS;
    private static final long WEEK_MS = 7L * DAY_MS;

    private IEssence ess;
    private I18n i18n;

    @BeforeEach
    public void setUp() {
        final ISettings settings = mock(ISettings.class);
        this.ess = mock(IEssence.class);
        when(this.ess.getSettings()).thenReturn(settings);
        when(this.ess.getLogger()).thenReturn(Logger.getAnonymousLogger());

        this.i18n = new I18n(this.ess);
        this.i18n.onEnable();
        this.i18n.updateLocale(Locale.ENGLISH.toLanguageTag());
        when(this.ess.getI18n()).thenReturn(this.i18n);
    }

    @AfterEach
    public void tearDown() {
        this.i18n.onDisable();
    }

    private static long fromNow(final long timestamp) {
        return timestamp - System.currentTimeMillis();
    }

    private static long calendarOffset(final int field, final int amount) {
        final Calendar calendar = new GregorianCalendar();
        calendar.add(field, amount);
        return calendar.getTimeInMillis() - System.currentTimeMillis();
    }

    private static void assertNear(final long expectedMillis, final long expectedToleranceMillis, final long timestamp, final String input) {
        final long actual = fromNow(timestamp);
        assertTrue(Math.abs(actual - expectedMillis) <= expectedToleranceMillis,
            () -> "\"" + input + "\" resolved to " + actual + "ms from now, expected " + expectedMillis + "ms");
    }

    private static void assertParsesTo(final long expectedMillis, final String input) throws Exception {
        assertNear(expectedMillis, TOLERANCE_MS, DateUtil.parseDateDiff(input, true), input);
    }

    private static void assertRejects(final String input) {
        final TranslatableException thrown = assertThrows(TranslatableException.class, () -> DateUtil.parseDateDiff(input, true));
        assertEquals("illegalDate", thrown.getTlKey(), () -> "wrong key for \"" + input + "\"");
    }

    // --- parsing: the forms the commands actually receive ---

    @Test
    public void parsesEverySupportedUnitSuffix() throws Exception {
        assertParsesTo(45L * SECOND_MS, "45s");
        assertParsesTo(30L * MINUTE_MS, "30m");
        assertParsesTo(3L * HOUR_MS, "3h");
        assertParsesTo(2L * DAY_MS, "2d");
        assertParsesTo(2L * WEEK_MS, "2w");
    }

    @Test
    public void parsesCalendarUnitsWithinTheirRealLength() throws Exception {
        final long month = fromNow(DateUtil.parseDateDiff("1mo", true));
        final long year = fromNow(DateUtil.parseDateDiff("1y", true));

        assertTrue(month >= 28L * DAY_MS - TOLERANCE_MS && month <= 31L * DAY_MS + TOLERANCE_MS, () -> "1mo was " + month + "ms");
        assertTrue(year >= 365L * DAY_MS - TOLERANCE_MS && year <= 366L * DAY_MS + TOLERANCE_MS, () -> "1y was " + year + "ms");
    }

    @Test
    public void parsesLongUnitNamesAsTheirShortSuffix() throws Exception {
        assertParsesTo(30L * MINUTE_MS, "30min");
        assertParsesTo(30L * MINUTE_MS, "30minutes");
        assertParsesTo(3L * HOUR_MS, "3hours");
        assertParsesTo(2L * DAY_MS, "2days");
        assertParsesTo(2L * WEEK_MS, "2weeks");
        assertParsesTo(28L * DAY_MS, "28days");

        final long longMonth = fromNow(DateUtil.parseDateDiff("1month", true));
        final long shortMonth = fromNow(DateUtil.parseDateDiff("1mo", true));
        assertTrue(Math.abs(longMonth - shortMonth) <= TOLERANCE_MS, "1month and 1mo must agree");
    }

    @Test
    public void parsesCombinedUnitsInDescendingOrder() throws Exception {
        assertParsesTo(90L * MINUTE_MS, "1h30m");
        assertParsesToWholeSeconds(86400L + 7200L + 180L + 4L, "1d2h3m4s");
        assertParsesToWholeSeconds(86400L + 7200L + 180L + 4L, "1d 2h 3m 4s");
        assertParsesToWholeSeconds(86400L + 7200L, "1d,2h");
        assertParsesToWholeSeconds(86400L + 7200L + 60L, "1d, 2h, 1m");
    }

    private static void assertParsesToWholeSeconds(final long expectedSeconds, final String input) throws Exception {
        assertNear(expectedSeconds * SECOND_MS, TOLERANCE_MS, DateUtil.parseDateDiff(input, true), input);
    }

    @Test
    public void treatsBareNumberAsSeconds() throws Exception {
        assertParsesTo(60L * SECOND_MS, "60");
        assertParsesTo(0L, "0");
    }

    @Test
    public void subtractsWhenFutureIsFalse() throws Exception {
        assertNear(-2L * HOUR_MS, TOLERANCE_MS, DateUtil.parseDateDiff("2h", false), "2h past");
        assertNear(-(DAY_MS + 30L * MINUTE_MS), TOLERANCE_MS, DateUtil.parseDateDiff("1d30m", false), "1d30m past");
    }

    @Test
    public void zeroLengthDurationIsNowForBothDirections() throws Exception {
        assertParsesTo(0L, "0s");
        assertParsesTo(0L, "0m");

        final long past = DateUtil.parseDateDiff("0s", false);
        assertTrue(Math.abs(fromNow(past)) <= TOLERANCE_MS, "0s in the past must still be now");
    }

    @Test
    public void emptyEpochOffsetsFromUnixEpoch() throws Exception {
        assertEquals(HOUR_MS, DateUtil.parseDateDiff("1h", true, true));
        assertEquals(DAY_MS, DateUtil.parseDateDiff("1d", true, true));
        assertEquals(WEEK_MS, DateUtil.parseDateDiff("1w", true, true));
        assertEquals(31L * DAY_MS, DateUtil.parseDateDiff("1mo", true, true));
        assertEquals(365L * DAY_MS, DateUtil.parseDateDiff("1y", true, true));
        assertEquals(90L * MINUTE_MS, DateUtil.parseDateDiff("1h30m", true, true));
        assertEquals(0L, DateUtil.parseDateDiff("0s", true, true));
        assertEquals(-HOUR_MS, DateUtil.parseDateDiff("1h", false, true));
        assertEquals(-DAY_MS, DateUtil.parseDateDiff("1d", false, true));
    }

    @Test
    public void suffixMatchingIsCaseInsensitive() throws Exception {
        assertParsesTo(HOUR_MS, "1H");
        assertParsesTo(2L * DAY_MS, "2D");
        assertParsesTo(MINUTE_MS, "1M");
        assertParsesTo(28L * DAY_MS, "4W");

        final long month = fromNow(DateUtil.parseDateDiff("1MO", true));
        assertTrue(month >= 28L * DAY_MS && month <= 31L * DAY_MS, () -> "1MO was " + month + "ms");
    }

    // --- parsing: clamp and rejected junk ---

    @Test
    public void capsFutureDurationsAtTenYears() throws Exception {
        final long tenYears = calendarOffset(Calendar.YEAR, 10);
        assertTrue(Math.abs(fromNow(DateUtil.parseDateDiff("200y", true)) - tenYears) <= TOLERANCE_MS, "200y must clamp to ten years");
        assertTrue(Math.abs(fromNow(DateUtil.parseDateDiff("100001y", true)) - tenYears) <= TOLERANCE_MS, "100001y must clamp to ten years");
        assertTrue(Math.abs(fromNow(DateUtil.parseDateDiff("10y", true)) - tenYears) <= TOLERANCE_MS, "10y must be exact");
    }

    @Test
    public void doesNotCapDurationsInThePast() throws Exception {
        assertNear(calendarOffset(Calendar.YEAR, -200), 2L * DAY_MS, DateUtil.parseDateDiff("200y", false), "200y past");
    }

    @Test
    public void rejectsDurationsWithAMinusSign() {
        assertRejects("-5m");
        assertRejects("-1d");
        assertRejects("-1d griefing");

        final TranslatableException past = assertThrows(TranslatableException.class, () -> DateUtil.parseDateDiff("-5m", false));
        assertEquals("illegalDate", past.getTlKey(), "wrong key for \"-5m\" in the past");
    }

    @Test
    public void rejectsABareNumberFollowedByProse() {
        assertRejects("5 apples");
        assertRejects("1x");
    }

    @Test
    public void rejectsFractions() {
        assertRejects("1.5h");
    }

    @Test
    public void rejectsLeadingJunk() {
        assertRejects("x5m");
        assertRejects("spam 5m");
    }

    @Test
    public void rejectsOutOfOrderUnits() {
        assertRejects("5m 2d");
    }

    @Test
    public void stillAcceptsAReasonAfterAUnitSuffixedDuration() throws Exception {
        assertParsesTo(5L * MINUTE_MS, "5m spam");
        assertParsesTo(DAY_MS, "1d griefing");
        assertParsesToWholeSeconds(86400L + 7200L, "1d 2h insulting staff");
    }

    @Test
    public void rejectsMalformedInputWithTheIllegalDateKey() {
        for (final String input : new String[]{"abc", "", " ", "m", "d", "hours", "just prose"}) {
            final TranslatableException thrown = assertThrows(TranslatableException.class, () -> DateUtil.parseDateDiff(input, true));
            assertEquals("illegalDate", thrown.getTlKey(), () -> "wrong key for \"" + input + "\"");
        }
    }

    @Test
    public void rejectsOversizedDigitsWithTheIllegalDateKey() {
        assertRejects("999999999999d");
        assertRejects("999999999999y");
    }

    // --- removeTimePattern: how /tempban and /tempbanip split duration from reason ---

    @Test
    public void removeTimePatternStripsLeadingDuration() {
        assertEquals("griefing", DateUtil.removeTimePattern("5m griefing"));
        assertEquals("spam", DateUtil.removeTimePattern("1d 2h spam"));
        assertEquals("hello", DateUtil.removeTimePattern("10s hello"));
        assertEquals("", DateUtil.removeTimePattern("5m"));
        assertEquals("", DateUtil.removeTimePattern("1d2h"));
        assertEquals("griefing", DateUtil.removeTimePattern("griefing"));
    }

    @Test
    public void pinnedQuirkRemoveTimePatternLeavesJunkBehind() {
        assertEquals("d spam", DateUtil.removeTimePattern("5m 2d spam"));
        assertEquals("apples", DateUtil.removeTimePattern("2 apples"));
        assertEquals("5m  reason", DateUtil.removeTimePattern("  5m  reason"));
        assertEquals("reason with 5m inside", DateUtil.removeTimePattern("reason with 5m inside"));
    }

    // --- formatting: the strings broadcast by the commands ---

    @Test
    public void formatsNowIncludingTheSubSecondBuffer() {
        assertEquals("now", DateUtil.formatDateDiff(System.currentTimeMillis()));
        assertEquals("now", DateUtil.formatDateDiff(System.currentTimeMillis() + 900L));
        assertEquals("now", DateUtil.formatDateDiff(System.currentTimeMillis() - 900L));
        assertEquals("1 second", DateUtil.formatDateDiff(System.currentTimeMillis() + 1100L));
    }

    @Test
    public void formatsUnitsWithSingularAndPlural() {
        assertEquals("2 seconds", formatOffset(2L * SECOND_MS));
        assertEquals("45 seconds", formatOffset(45L * SECOND_MS));
        assertEquals("1 minute 5 seconds", formatOffset(65L * SECOND_MS));
        assertEquals("1 hour", formatOffset(HOUR_MS));
        assertEquals("2 hours", formatOffset(2L * HOUR_MS));
        assertEquals("1 day", formatOffset(DAY_MS));
        assertEquals("3 days 4 hours 5 minutes", formatOffset(3L * DAY_MS + 4L * HOUR_MS + 5L * MINUTE_MS));
        assertEquals("1 day 2 hours", formatOffset(26L * HOUR_MS));
    }

    @Test
    public void formatsPastDurationsWithoutAgo() {
        assertEquals("2 hours", formatOffset(-2L * HOUR_MS));
        assertEquals("1 day", formatOffset(-DAY_MS));
    }

    @Test
    public void formatsWeeksAsDays() throws Exception {
        assertEquals("14 days", DateUtil.formatDateDiff(DateUtil.parseDateDiff("2w", true)));
    }

    @Test
    public void formatsAtMostThreeComponents() {
        final Calendar calendar = new GregorianCalendar();
        calendar.add(Calendar.YEAR, 1);
        calendar.add(Calendar.MONTH, 2);
        calendar.add(Calendar.DAY_OF_MONTH, 3);
        calendar.add(Calendar.HOUR_OF_DAY, 4);
        calendar.add(Calendar.MINUTE, 5);
        calendar.add(Calendar.SECOND, 6);

        assertEquals("1 year 2 months 3 days", DateUtil.formatDateDiff(calendar.getTimeInMillis()));
    }

    @Test
    public void roundTripsCommandDurationsBackToDisplayText() throws Exception {
        assertEquals("1 day", DateUtil.formatDateDiff(DateUtil.parseDateDiff("1d", true)));
        assertEquals("7 days", DateUtil.formatDateDiff(DateUtil.parseDateDiff("7d", true)));
        assertEquals("1 hour 30 minutes", DateUtil.formatDateDiff(DateUtil.parseDateDiff("1h30m", true)));
        assertEquals("30 seconds", DateUtil.formatDateDiff(DateUtil.parseDateDiff("30s", true)));
        assertEquals("1 minute 30 seconds", DateUtil.formatDateDiff(DateUtil.parseDateDiff("90s", true)));
        assertEquals("1 year", DateUtil.formatDateDiff(DateUtil.parseDateDiff("1y", true)));
        assertEquals("1 month", DateUtil.formatDateDiff(DateUtil.parseDateDiff("1mo", true)));
        assertEquals("1 year 2 months 3 days", DateUtil.formatDateDiff(DateUtil.parseDateDiff("1y2mo3d4h", true)));
    }

    @Test
    public void pinnedQuirkFormatMutatesTheFromCalendar() {
        final Calendar from = new GregorianCalendar();
        final Calendar to = new GregorianCalendar();
        to.add(Calendar.HOUR_OF_DAY, 2);

        final long fromBefore = from.getTimeInMillis();
        final long toBefore = to.getTimeInMillis();

        assertEquals("2 hours", DateUtil.formatDateDiff(from, to));
        assertEquals(toBefore, to.getTimeInMillis(), "the target calendar is restored after the buffer");
        assertTrue(Math.abs(from.getTimeInMillis() - fromBefore - 2L * HOUR_MS) <= TOLERANCE_MS,
            () -> "the source calendar was left " + (from.getTimeInMillis() - fromBefore) + "ms away from now");
    }

    @Test
    public void formatsIdenticalCalendarsAsNow() {
        final Calendar calendar = new GregorianCalendar();
        final long before = calendar.getTimeInMillis();

        assertEquals("now", DateUtil.formatDateDiff(calendar, calendar));
        assertEquals(before, calendar.getTimeInMillis());
    }

    @Test
    public void formatsAbsoluteTimestampWithTheCurrentLocale() {
        final String formatted = DateUtil.formatDate(1700000000000L, this.ess);

        assertTrue(formatted.contains("2023"), () -> "unexpected absolute date \"" + formatted + "\"");
        assertTrue(formatted.contains(":"), () -> "unexpected absolute date \"" + formatted + "\"");
    }

    private static String formatOffset(final long offsetMillis) {
        final Calendar calendar = new GregorianCalendar();
        calendar.add(Calendar.MILLISECOND, (int) offsetMillis);
        return DateUtil.formatDateDiff(calendar.getTimeInMillis());
    }
}
