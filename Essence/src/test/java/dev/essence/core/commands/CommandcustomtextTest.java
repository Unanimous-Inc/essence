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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockito.invocation.InvocationOnMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * Pins which chapter and page {@code /customtext} picks for each way it can be typed.
 *
 * <p>The command chooses between passing the command label as the chapter name and passing the first argument as
 * one, and the guard that made that choice also tested the command label with {@code NumberUtil.isInt}, a test that
 * cannot be true once the label is known to be {@code customtext}. These cases fix the resulting behaviour of the three
 * invocations a server owner uses — {@code /customtext}, {@code /customtext 5} and {@code /customtext chapter 2} — so
 * removing that dead test stays provably a no-op.</p>
 *
 * <p>{@code custom.txt} is written into the data folder with the shape the shipped file has: a chapter heading on the
 * first line, a chapter body longer than one page, and a second chapter. The {@link CommandSource} is a recording mock,
 * so the log below is the whole user-visible result, translations included.</p>
 */
public class CommandcustomtextTest {

    private static final int CHAPTER_BODY_LINES = 12;

    private static ServerMock server;
    private static Essence ess;
    private static Commandcustomtext command;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        writeCustomTxt();
        command = new Commandcustomtext();
        command.setEssence(ess);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @Test
    public void noArgumentsShowsTheFirstPageOfTheCustomtextChapter() throws Exception {
        final List<String> log = render();

        assertEquals(chapterBody(1, 9), log,
            "/customtext reads the command label as the chapter name and shows the first nine lines of that chapter");
    }

    @Test
    public void numericArgumentShowsTheChapterIndex() throws Exception {
        final List<String> log = render("5");

        assertEquals(Arrays.asList("tl infoChapter", "msg Customtext, Vote"), log,
            "the argument is taken as the chapter name, and a chaptered document answers a numeric chapter with its index");
    }

    @Test
    public void absentChapterNameIsReportedWithItsPageArgument() throws Exception {
        final List<String> log = render("chapter", "2");

        assertEquals(Arrays.asList("tl infoUnknownChapter"), log,
            "the first argument is the chapter name and the second its page, so a chapter that does not exist is rejected");
    }

    private static List<String> render(final String... args) throws Exception {
        final List<String> log = new ArrayList<>();
        command.run(server, sender(log), "customtext", args);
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

    private static List<String> chapterBody(final int from, final int to) {
        final List<String> lines = new ArrayList<>();
        for (int i = from; i <= to; i++) {
            lines.add("msg §rbody-" + i);
        }
        return lines;
    }

    private static void writeCustomTxt() throws IOException {
        final StringBuilder content = new StringBuilder();
        content.append("#Customtext\n");
        for (int i = 1; i <= CHAPTER_BODY_LINES; i++) {
            content.append("body-").append(i).append('\n');
        }
        content.append("#Vote\n");
        content.append("vote-1\n");
        final File file = new File(ess.getDataFolder(), "custom.txt");
        Files.write(file.toPath(), content.toString().getBytes(StandardCharsets.UTF_8));
    }
}
