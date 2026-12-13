package dev.essence.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class WarningsTest {

    private static final long TIME = 1_700_000_000_000L;

    private static Warnings.Warning roundTrip(final String issuer, final String reason) {
        final Warnings.Warning written = new Warnings.Warning(TIME, issuer, reason);
        final String record = written.serialize();
        assertEquals(2, countUnescapedSeparators(record), "record must keep exactly two field separators");
        final Warnings.Warning read = Warnings.Warning.parse(record);
        assertNotNull(read, "serialized record must parse: " + record);
        assertEquals(TIME, read.getTime());
        assertEquals(issuer, read.getIssuer());
        assertEquals(reason, read.getReason());
        return read;
    }

    private static int countUnescapedSeparators(final String record) {
        int separators = 0;
        for (int i = 0; i < record.length(); i++) {
            if (record.charAt(i) == '\\') {
                i++;
                continue;
            }
            if (record.charAt(i) == ';') {
                separators++;
            }
        }
        return separators;
    }

    @Test
    public void testSemicolonRoundTrips() {
        final Warnings.Warning read = roundTrip("Steve", "griefing; stole diamonds");
        assertEquals("griefing; stole diamonds", read.getReason());
        assertEquals("Steve", read.getIssuer());
    }

    @Test
    public void testBackslashRoundTrips() {
        roundTrip("Steve", "used \\bind to grief");
        roundTrip("Steve", "path C:\\server\\plugins");
    }

    @Test
    public void testTrailingBackslashRoundTrips() {
        final Warnings.Warning read = roundTrip("Steve", "reason ending with \\");
        assertEquals("reason ending with \\", read.getReason());

        final Warnings.Warning many = roundTrip("Steve", "\\\\\\\\");
        assertEquals("\\\\\\\\", many.getReason());
    }

    @Test
    public void testSemicolonAndBackslashTogetherRoundTrip() {
        roundTrip("Steve", "griefing; \\ then left");
        roundTrip("Steve", "\\;");
        roundTrip("Steve", ";\\;");
    }

    @Test
    public void testEmptyReasonRoundTrips() {
        roundTrip("Steve", "");
        assertEquals("", roundTrip("Steve", "").getReason());
    }

    @Test
    public void testIssuerWithSeparatorDoesNotShiftFields() {
        roundTrip("St;eve", "griefing; stole diamonds");
        final Warnings.Warning read = Warnings.Warning.parse(
                new Warnings.Warning(TIME, "St;eve", "griefing; stole diamonds").serialize());
        assertNotNull(read);
        assertEquals("St;eve", read.getIssuer());
        assertEquals("griefing; stole diamonds", read.getReason());
    }

    @Test
    public void testNewlinesAreFlattened() {
        final String record = new Warnings.Warning(TIME, "Steve", "line one\nline two\rline three").serialize();
        final Warnings.Warning read = Warnings.Warning.parse(record);
        assertNotNull(read);
        assertEquals("line one line two line three", read.getReason());
    }

    @Test
    public void testLegacyRecordParsesAsBefore() {
        final Warnings.Warning plain = Warnings.Warning.parse("1700000000000;Steve;griefing stole diamonds");
        assertNotNull(plain);
        assertEquals(1_700_000_000_000L, plain.getTime());
        assertEquals("Steve", plain.getIssuer());
        assertEquals("griefing stole diamonds", plain.getReason());

        final Warnings.Warning slash = Warnings.Warning.parse("1700000000000;Steve;griefing/ stole diamonds");
        assertNotNull(slash);
        assertEquals("griefing/ stole diamonds", slash.getReason());

        final Warnings.Warning extra = Warnings.Warning.parse("1700000000000;Steve;griefing; stole diamonds");
        assertNotNull(extra);
        assertEquals("Steve", extra.getIssuer());
        assertEquals("griefing; stole diamonds", extra.getReason());
    }

    @Test
    public void testMalformedRecordsAreRejected() {
        assertNull(Warnings.Warning.parse(null));
        assertNull(Warnings.Warning.parse(""));
        assertNull(Warnings.Warning.parse("Steve;griefing"));
        assertNull(Warnings.Warning.parse("not-a-time;Steve;griefing"));
    }
}
