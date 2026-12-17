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
package dev.essence.core.config.reload;

import dev.essence.core.Essence;
import dev.essence.core.Kit;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /essence reload} does with a file an operator has broken and with one they have edited.
 * <p>
 * The two behaviours that matter are the ones the command used to get wrong. A malformed file used to be renamed
 * {@code <file>.broken.<epoch>} and its store rebuilt from an empty node, so a typo in {@code kits.yml} plus one
 * command wiped every kit and moved the operator's file out from under them; and a reload that worked reported only
 * that it had worked, so nothing said what actually changed.
 * <p>
 * The plugin is loaded once for the whole class, as in {@code MailTest}, because a per-test MockBukkit load costs more
 * memory than the CI worker has.
 */
public class ReloadCommandTest {

    /** A kits.yml whose tab-indented line 7 the YAML parser refuses, at a line the reply has to name. */
    private static final String BROKEN_KITS = "kits:\n"
            + "  tools:\n"
            + "    delay: 10\n"
            + "    items:\n"
            + "      - stonesword 1\n"
            + "  broken:\n"
            + "\tdelay: 5\n";

    private static ServerMock server;

    private static Essence ess;

    private static File kitsFile;

    private static File customItemsFile;

    private static String originalKits;

    private static String originalCustomItems;

    @BeforeAll
    public static void loadPlugin() throws IOException {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        kitsFile = new File(ess.getDataFolder(), "kits.yml");
        customItemsFile = new File(ess.getDataFolder(), "custom_items.yml");
        originalKits = read(kitsFile);
        originalCustomItems = read(customItemsFile);
        assertTrue(originalKits.contains("kits:"), "the shipped kits.yml should define kits, found " + originalKits);
    }

    @AfterAll
    public static void unloadPlugin() {
        MockBukkit.unmock();
    }

    @BeforeEach
    public void restoreTheShippedFiles() throws IOException {
        // A previous test may have reloaded an edited or broken file, so every test starts from a reload of the shipped
        // content and only then changes the file it is about.
        write(kitsFile, originalKits);
        write(customItemsFile, originalCustomItems);
        this.reload();
    }

    @Test
    public void aMalformedKitsFileIsRefusedAndLeftExactlyAsItWas() throws Exception {
        final TreeSet<String> kitsBefore = new TreeSet<>(ess.getKits().getKitKeys());
        assertTrue(kitsBefore.contains("tools"), "the fixture needs the shipped kits loaded, got " + kitsBefore);
        final List<String> itemsBefore = new Kit("tools", ess).getItems();
        assertFalse(itemsBefore.isEmpty(), "the tools kit should hold items before the file is broken");

        write(kitsFile, BROKEN_KITS);
        final byte[] brokenBytes = Files.readAllBytes(kitsFile.toPath());
        final EssenceConfiguration.ParseFailure parsed = EssenceConfiguration.parse(kitsFile).getFailure();
        assertNotNull(parsed, "the fixture has to be one the parser refuses");
        assertTrue(parsed.getLine() > 0, "the parser has to name a line for this fixture, got " + parsed.getLine());

        final String said = plain(this.reload());

        assertEquals(kitsBefore, new TreeSet<>(ess.getKits().getKitKeys()),
                "a refused reload must keep every kit that was live before it, whatever the file now says");
        assertEquals(itemsBefore, new Kit("tools", ess).getItems(),
                "the tools kit has to keep claiming from the values loaded before the file was broken");
        assertArrayEquals(brokenBytes, Files.readAllBytes(kitsFile.toPath()),
                "the operator's file has to be byte-identical after a refused reload, at " + kitsFile);
        assertFalse(this.hasBackupOf(kitsFile), "a reload must not leave a .broken copy beside " + kitsFile);

        assertTrue(said.contains("kits.yml"), "the reply has to name the file that refused the reload: " + said);
        assertTrue(said.contains("line " + parsed.getLine()),
                "the reply has to name the line the parser reported, " + parsed.getLine() + ": " + said);
        final String expected = plain(parsed.getExpectation());
        assertTrue(expected.length() > 4, "the fixture has to make the parser say what it expected, got " + expected);
        assertTrue(said.contains(expected),
                "the reply has to carry what the parser expected, \"" + expected + "\": " + said);
    }

    @Test
    public void anEditedKitIsLiveAfterTheReloadAndTheReplySaysHowManyChanged() throws Exception {
        final String edited = originalKits.replace("- stonesword 1", "- diamondsword 1");
        assertTrue(edited.contains("- diamondsword 1"), "the fixture has to actually change the kit, found " + edited);

        write(kitsFile, edited);
        final String said = plain(this.reload());

        final Map<String, Object> tools = ess.getKits().getKit("tools");
        assertNotNull(tools, "the tools kit should still be there after the reload");
        final Object items = tools.get("items");
        assertNotNull(items, "the tools kit should still list its items after the reload");
        assertTrue(items.toString().contains("diamondsword 1"),
                "the edit on disk has to be live after the reload, the kit holds " + items);
        assertTrue(said.contains("kits.yml"), "the reply has to say which file it read: " + said);
        assertTrue(said.contains("1 changed"),
                "the reply has to count the kit that changed rather than only say reloaded: " + said);
    }

    @Test
    public void aBrokenFileRefusesTheWholeBatch() {
        write(customItemsFile, originalCustomItems + "  pebble: gravel\n");
        write(kitsFile, BROKEN_KITS);

        final String said = plain(this.reload());

        assertFalse(ess.getCustomItemResolver().getNames().contains("pebble"),
                "a broken kits.yml has to keep the whole batch from being applied, so custom_items.yml is not read");
        assertTrue(said.contains("kits.yml"), "the reply has to name the file that refused the batch: " + said);
        assertFalse(said.contains("custom_items.yml"),
                "a refused batch must not report per-file results for files it did not apply: " + said);
    }

    private String reload() {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drainMessages(console);
        assertTrue(server.dispatchCommand(console, "ess reload"), "the reload command should run");
        return messages(console);
    }

    private boolean hasBackupOf(final File file) {
        final File[] siblings = file.getParentFile().listFiles();
        if (siblings == null) {
            return false;
        }
        for (final File sibling : siblings) {
            if (sibling.getName().startsWith(file.getName() + ".broken.")) {
                return true;
            }
        }
        return false;
    }

    private static String read(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static void write(final File file, final String content) {
        try {
            EssenceConfiguration.flushPendingWrites();
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException failed) {
            throw new IllegalStateException("could not write " + file, failed);
        }
    }

    private static void drainMessages(final MessageTarget target) {
        String next = target.nextMessage();
        while (next != null) {
            next = target.nextMessage();
        }
    }

    private static String messages(final MessageTarget target) {
        final List<String> said = new ArrayList<>();
        String next = target.nextMessage();
        while (next != null) {
            said.add(next);
            next = target.nextMessage();
        }
        return String.join("\n", said);
    }

    private static String plain(final String text) {
        return ChatColor.stripColor(text).replaceAll("<[^>]+>", "");
    }
}
