package dev.essence.core.textreader;

import dev.essence.core.CommandSource;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.InvocationOnMock;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Pins how {@link TextPager} slices a document into pages and which feedback lines it emits.
 *
 * <p>The pager talks to a {@link CommandSource} only through {@code sendMessage} and
 * {@code sendTl}, so a recording mock captures the whole user-visible result, ordering
 * included, without a live server or a translation bundle.</p>
 */
public class TextPagerTest {

    private static final int PAGE_SIZE = 9;
    private static final int ONE_PAGE_SIZE = 20;

    @Test
    public void emptyDocumentIsReportedAsUnknownChapter() {
        final List<String> log = render(text(Collections.emptyList()), null, null, "help", false);
        assertEquals(list("tl infoUnknownChapter"), log,
                "a zero-line document has zero pages, so page 1 is rejected");
    }

    @Test
    public void blankOnlyDocumentIsOnePage() {
        final List<String> log = render(text(list("")), null, null, "help", false);
        assertEquals(list("tl infoPages 1 1 Help", "msg §r"), log);
    }

    @Test
    public void singleLineRendersOnOnePage() {
        final List<String> log = render(text(list("only")), null, null, "help", false);
        assertEquals(list("tl infoPages 1 1 Help", "msg §ronly"), log);
        assertFalse(hasNextPageHint(log));
    }

    @Test
    public void exactlyNineLinesFillOnePage() {
        final List<String> log = render(text(lines(1, 9)), null, null, "help", false);
        assertEquals("tl infoPages 1 1 Help", log.get(0));
        assertEquals(9, messages(log).size());
        assertEquals("msg §rline-1", log.get(1));
        assertEquals("msg §rline-9", log.get(log.size() - 1));
        assertFalse(hasNextPageHint(log));
    }

    @Test
    public void tenLinesSplitAcrossTwoPages() {
        final List<String> first = render(text(lines(1, 10)), "1", null, "help", false);
        assertEquals("tl infoPages 1 2 Help", first.get(0));
        assertEquals(lineMessages(1, 9), messages(first));
        assertEquals("tl readNextPage help 2", first.get(first.size() - 1));

        final List<String> second = render(text(lines(1, 10)), "2", null, "help", false);
        assertEquals(list("tl infoPages 2 2 Help", "msg §rline-10"), second);
    }

    @Test
    public void twentySevenLinesGiveThreePages() {
        final List<String> first = render(text(lines(1, 27)), null, null, "help", false);
        assertEquals("tl infoPages 1 3 Help", first.get(0));
        assertEquals(lineMessages(1, 9), messages(first));
        assertEquals("tl readNextPage help 2", first.get(first.size() - 1));

        final List<String> last = render(text(lines(1, 27)), "3", null, "help", false);
        assertEquals("tl infoPages 3 3 Help", last.get(0));
        assertEquals(lineMessages(19, 27), messages(last));
        assertFalse(hasNextPageHint(last));
    }

    @Test
    public void pageBeyondLastPageIsUnknown() {
        final List<String> log = render(text(lines(1, 27)), "4", null, "help", false);
        assertEquals(list("tl infoUnknownChapter"), log);
    }

    @Test
    public void pageZeroClampsToFirstPage() {
        assertEquals(render(text(lines(1, 27)), null, null, "help", false),
                render(text(lines(1, 27)), "0", null, "help", false));
    }

    @Test
    public void negativePageNumberClampsToFirstPage() {
        final List<String> log = render(text(lines(1, 27)), "-1", null, "help", false);
        assertEquals(render(text(lines(1, 27)), null, null, "help", false), log,
                "a signed integer is a page number, and page numbers below 1 clamp to page 1");
    }

    @Test
    public void overflowingPageNumberIsUnknown() {
        final List<String> log = render(text(lines(1, 27)), "99999999999999999999", null, "help", false);
        assertEquals(list("tl infoUnknownChapter"), log,
                "a page number that does not fit an int is rejected instead of read as page 1");
    }

    @Test
    public void overLongLinesArePassedThroughUnwrapped() {
        final String longLine = repeat('x', 300);
        final String mediumLine = repeat('y', 120);
        final List<String> source = new ArrayList<>(list(longLine, mediumLine));
        source.addAll(lines(1, 7));

        final List<String> log = render(text(source), "1", null, "help", false);
        final List<String> messages = messages(log);
        assertEquals(PAGE_SIZE, messages.size(), "a long line still counts as one line");
        assertEquals("msg §r" + longLine, messages.get(0));
        assertEquals("msg §r" + mediumLine, messages.get(1));
    }

    @Test
    public void blankLineKeepsItsResetPrefix() {
        final List<String> log = render(text(Arrays.asList("first", "", "third")), null, null, "help", false);
        assertEquals(list("msg §rfirst", "msg §r", "msg §rthird"), messages(log));
    }

    @Test
    public void commandNameDrivesHeaderWording() {
        final List<String> split = render(text(lines(1, 20)), null, null, "help test", false);
        assertEquals("tl infoPages 1 3 Help: test", split.get(0));

        final List<String> single = render(text(lines(1, 20)), null, null, "ess", false);
        assertEquals("tl infoPages 1 3 Ess", single.get(0));
    }

    @Test
    public void nullCommandNameSuppressesHeaderAndFooter() {
        final List<String> log = render(text(lines(1, 20)), null, null, null, false);
        assertEquals(lineMessages(1, 9), messages(log));
        assertTrue(log.stream().noneMatch(entry -> entry.startsWith("tl ")),
                "no 'page 1 of N' line and no next-page hint without a command name");
    }

    @Test
    public void leadingHashDocumentShowsChapterIndex() {
        final List<String> log = render(chaptered(), null, null, "help", false);
        assertEquals(list("tl infoChapter", "msg ChapterOne, ChapterTwo"), log);
    }

    @Test
    public void numericPageOnChapteredDocumentStillShowsIndex() {
        assertEquals(render(chaptered(), null, null, "help", false),
                render(chaptered(), "2", null, "help", false));
    }

    @Test
    public void onePageModeWithLeadingHashRendersNothing() {
        final List<String> log = render(chaptered(), null, null, "help", true);
        assertEquals(Collections.emptyList(), log,
                "one-page mode returns before the chapter index, so a chaptered document shows nothing");
    }

    @Test
    public void chapterFirstPageRendersFirstNineLines() {
        final List<String> log = render(chaptered(), "chapter_one", null, "help", false);
        assertEquals("tl infoChapterPages Help: chapter_one 1 2", log.get(0));
        assertEquals(chapterMessages(1, 9), messages(log));
        assertEquals("tl readNextPage help chapter_one 2", log.get(log.size() - 1));
    }

    @Test
    public void chapterSecondPageRendersRemainder() {
        final List<String> log = render(chaptered(), "chapter_one", "2", "help", false);
        assertEquals("tl infoChapterPages Help: chapter_one 2 2", log.get(0));
        assertEquals(chapterMessages(10, 15), messages(log));
        assertFalse(hasNextPageHint(log));
    }

    @Test
    public void chapterPageBeyondLastIsUnknown() {
        final List<String> log = render(chaptered(), "chapter_one", "5", "help", false);
        assertEquals(list("tl infoUnknownChapter"), log,
                "a chapter page past the end is rejected like a page past the end of a single-chapter document");
    }

    @Test
    public void chapterPageZeroAndNonNumericFallBackToFirstPage() {
        final List<String> first = render(chaptered(), "chapter_one", null, "help", false);
        assertEquals(first, render(chaptered(), "chapter_one", "0", "help", false));
        assertEquals(first, render(chaptered(), "chapter_one", "letter", "help", false));
    }

    @Test
    public void unknownChapterNameIsReported() {
        final List<String> log = render(chaptered(), "chapter_three", null, "help", false);
        assertEquals(list("tl infoUnknownChapter"), log);
    }

    @Test
    public void chapterLookupLowerCasesTheRequestedName() {
        final List<String> log = render(chaptered(), "CHaPtEr_OnE", null, "help", false);
        assertEquals("tl infoChapterPages Help: CHaPtEr_OnE 1 2", log.get(0));
        assertEquals(chapterMessages(1, 9), messages(log));
    }

    @Test
    public void loneHashLineEndsTheChapter() {
        final List<String> lines = list("#Chapter", "body-1", "#", "after-chapter");
        final List<String> log = render(text(lines, list("Chapter"), Collections.singletonMap("chapter", 0)),
                "chapter", null, "help", false);
        assertEquals(list("tl infoChapterPages Help: chapter 1 1", "msg §rbody-1"), log,
                "a bare '#' terminates the chapter range even though it is kept as content");
    }

    @Test
    public void onePageModePagesTwentyLinesAtATime() {
        final List<String> first = render(text(lines(1, 25)), null, null, "help", true);
        assertEquals(lineMessages(1, ONE_PAGE_SIZE), messages(first));
        assertTrue(first.stream().noneMatch(entry -> entry.startsWith("tl ")));

        final List<String> second = render(text(lines(1, 25)), "2", null, "help", true);
        assertEquals(lineMessages(21, 25), messages(second),
                "one-page mode pages at twenty lines, so page 2 holds the remainder");
    }

    @Test
    public void onePageModeReachesLinesPastTwenty() {
        final List<String> second = render(text(lines(1, 30)), "2", null, "help", true);
        assertEquals(lineMessages(21, 30), messages(second));

        final List<String> third = render(text(lines(1, 30)), "3", null, "help", true);
        assertEquals(list("tl infoUnknownChapter"), third, "thirty lines fill two twenty-line pages");
    }

    @Test
    public void onePageChapterModePagesTwentyLinesAtATime() {
        final List<String> first = render(longChaptered(25), "long", null, "help", true);
        assertEquals(chapterMessages(1, ONE_PAGE_SIZE), messages(first));
        assertTrue(first.stream().noneMatch(entry -> entry.startsWith("tl ")));

        final List<String> second = render(longChaptered(25), "long", "2", "help", true);
        assertEquals(chapterMessages(21, 25), messages(second),
                "one-page mode pages chapters at twenty lines instead of repeating page 1");
    }

    private static List<String> render(final IText text, final String page, final String chapterPage,
                                       final String commandName, final boolean onePage) {
        final List<String> log = new ArrayList<>();
        new TextPager(text, onePage).showPage(page, chapterPage, commandName, sender(log));
        return log;
    }

    private static CommandSource sender(final List<String> log) {
        return mock(CommandSource.class, (InvocationOnMock invocation) -> {
            final String method = invocation.getMethod().getName();
            final Object[] args = invocation.getArguments();
            if ("sendMessage".equals(method)) {
                log.add("msg " + args[0]);
                return null;
            }
            if ("sendTl".equals(method)) {
                log.add("tl " + joinTranslation(args));
                return null;
            }
            return invocation.getMethod().getReturnType() == boolean.class ? Boolean.FALSE : null;
        });
    }

    private static String joinTranslation(final Object[] args) {
        final StringBuilder sb = new StringBuilder(String.valueOf(args[0]));
        for (int i = 1; i < args.length; i++) {
            if (args[i] instanceof Object[]) {
                for (final Object element : (Object[]) args[i]) {
                    sb.append(' ').append(element);
                }
            } else {
                sb.append(' ').append(args[i]);
            }
        }
        return sb.toString();
    }

    private static List<String> messages(final List<String> log) {
        final List<String> messages = new ArrayList<>();
        for (final String entry : log) {
            if (entry.startsWith("msg ")) {
                messages.add(entry);
            }
        }
        return messages;
    }

    private static boolean hasNextPageHint(final List<String> log) {
        return log.stream().anyMatch(entry -> entry.startsWith("tl readNextPage"));
    }

    private static List<String> lines(final int from, final int to) {
        final List<String> lines = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            lines.add("line-" + i);
        }
        return lines;
    }

    private static List<String> list(final String... items) {
        return Arrays.asList(items);
    }

    private static String repeat(final char character, final int count) {
        final char[] chars = new char[count];
        Arrays.fill(chars, character);
        return new String(chars);
    }

    private static List<String> lineMessages(final int from, final int to) {
        final List<String> messages = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            messages.add("msg §rline-" + i);
        }
        return messages;
    }

    private static List<String> chapterMessages(final int from, final int to) {
        final List<String> messages = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            messages.add("msg §rone-" + i);
        }
        return messages;
    }

    private static IText chaptered() {
        final List<String> lines = new ArrayList<>();
        lines.add("#Chapter One");
        lines.addAll(chapterBody());
        lines.add("#Chapter Two");
        lines.add("two-1");
        lines.add("two-2");
        final Map<String, Integer> bookmarks = new LinkedHashMap<>();
        bookmarks.put("chapter_one", 0);
        bookmarks.put("chapter_two", 16);
        return text(lines, list("ChapterOne", "ChapterTwo"), bookmarks);
    }

    private static IText longChaptered(final int bodyLines) {
        final List<String> lines = new ArrayList<>();
        lines.add("#Long");
        for (int i = 1; i <= bodyLines; i++) {
            lines.add("one-" + i);
        }
        return text(lines, list("Long"), Collections.singletonMap("long", 0));
    }

    private static List<String> chapterBody() {
        final List<String> body = new ArrayList<>();
        for (int i = 1; i <= 15; i++) {
            body.add("one-" + i);
        }
        return body;
    }

    private static IText text(final List<String> lines) {
        return text(lines, Collections.emptyList(), Collections.emptyMap());
    }

    private static IText text(final List<String> lines, final List<String> chapters,
                              final Map<String, Integer> bookmarks) {
        return new StubText(lines, chapters, bookmarks);
    }

    private static final class StubText implements IText {
        private final transient List<String> lines;
        private final transient List<String> chapters;
        private final transient Map<String, Integer> bookmarks;

        private StubText(final List<String> lines, final List<String> chapters,
                         final Map<String, Integer> bookmarks) {
            this.lines = lines;
            this.chapters = chapters;
            this.bookmarks = bookmarks;
        }

        @Override
        public List<String> getLines() {
            return this.lines;
        }

        @Override
        public List<String> getChapters() {
            return this.chapters;
        }

        @Override
        public Map<String, Integer> getBookmarks() {
            return this.bookmarks;
        }
    }
}
