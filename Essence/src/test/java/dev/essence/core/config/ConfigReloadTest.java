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
package dev.essence.core.config;

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.Kit;
import org.bukkit.ChatColor;
import org.bukkit.World;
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
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /essence reload [all|file]} does to a running server: a kit amount, a warp world and a message
 * string are live one tick later without a restart, a file that does not parse is refused by file, line and
 * expectation while the running configuration keeps what it had, and an entry the reader cannot use is refused by
 * key rather than served.
 *
 * <p>The read and the swap are separated, so every case that expects a change ticks the scheduler once: what the
 * command reports is what the tick applied, and nothing the command printed can have been a read of a file the
 * plugin never swapped.</p>
 *
 * <p>The plugin is loaded once for the whole class, as in {@code MailTest}, because a per-case MockBukkit load costs
 * more memory than the CI worker has. Each case writes the file it needs first, so no case depends on the values the
 * one before it left behind.</p>
 */
public class ConfigReloadTest {

    private static final String KITS_WITH_STONE = "kits:\n"
            + "  probe:\n"
            + "    delay: 10\n"
            + "    items:\n"
            + "    - stone 1\n";

    private static final String KITS_WITH_STONE_SIXTEEN = "kits:\n"
            + "  probe:\n"
            + "    delay: 10\n"
            + "    items:\n"
            + "    - stone 16\n";

    private static ServerMock server;
    private static Essence ess;
    private static World worldA;
    private static World worldB;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        worldA = server.addSimpleWorld("world_a");
        worldB = server.addSimpleWorld("world_b");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        EssenceConfiguration.flushPendingWrites();
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeTheRunningFiles() throws Exception {
        write(kitsFile(), KITS_WITH_STONE);
        write(warpFile("probe"), warpAt(worldA));
        reload("kits.yml");
        reload("warps");
        assertTrue(items(ess, "probe").contains("stone 1"),
                "the fixture kit was not loaded, so no case here reloads the kit it names");
        assertEquals("world_a", ess.getWarps().getWarpWorld("probe"),
                "the fixture warp was not loaded, so no case here reloads the warp it names");
    }

    @Test
    public void aKitAmountAWarpWorldAndAMessageStringAreLiveAfterOneReload() throws Exception {
        write(kitsFile(), KITS_WITH_STONE_SIXTEEN);
        write(warpFile("probe"), warpAt(worldB));
        write(messagesFile(), "reloadProbe=after the reload\n");

        reload("all");

        assertTrue(items(ess, "probe").contains("stone 16"),
                "the kit still hands out the amount from before the reload: " + items(ess, "probe"));
        assertEquals("world_b", ess.getWarps().getWarpWorld("probe"),
                "the warp still points at the world from before the reload");
        assertEquals("after the reload", I18n.tlLocale(Locale.ENGLISH, "reloadProbe"),
                "the message bundle still serves the string from before the reload");
    }

    @Test
    public void theNewValueIsNotLiveUntilTheTickThatSwapsItIn() throws Exception {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);
        write(kitsFile(), KITS_WITH_STONE_SIXTEEN);

        assertTrue(server.dispatchCommand(console, "ess reload kits.yml"), "the reload command should run");

        assertTrue(items(ess, "probe").contains("stone 1"),
                "the kit changed before the tick that swaps the candidate in, so a handler running later in this tick can read a store that was swapped under it");
        server.getScheduler().performTicks(1L);
        assertTrue(items(ess, "probe").contains("stone 16"),
                "the kit did not change on the tick the reload promised");
    }

    @Test
    public void aFileThatDoesNotParseIsRefusedByFileAndLineAndLeavesTheKitsAlone() throws Exception {
        final String broken = "kits: [probe\n";
        write(kitsFile(), broken);
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "ess reload kits.yml"), "the reload command should run");
        server.getScheduler().performTicks(1L);

        final String said = plain(messages(console));
        assertTrue(said.contains(kitsFile().getPath()), "the refusal has to name the file, got: " + said);
        assertTrue(Pattern.compile("line \\d+").matcher(said).find(),
                "the refusal has to name the line the parser stopped at, got: " + said);
        assertTrue(said.contains("expected"), "the refusal has to say what the parser expected, got: " + said);
        assertTrue(items(ess, "probe").contains("stone 1"),
                "a refused reload changed the kits the plugin serves: " + items(ess, "probe"));
        assertTrue(kitsFile().isFile(),
                "a refused reload moved the file aside, so the admin's edit is gone from where they left it");
    }

    @Test
    public void aKitWithATextDelayIsRefusedByKeyInsteadOfFailingAtTheClaim() throws Exception {
        write(kitsFile(), "kits:\n"
                + "  probe:\n"
                + "    delay: soon\n"
                + "    items:\n"
                + "    - stone 16\n");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "ess reload kits.yml"), "the reload command should run");
        server.getScheduler().performTicks(1L);

        final String said = plain(messages(console));
        assertTrue(said.contains("kits.probe.delay"), "the refusal has to name the key, got: " + said);
        assertTrue(said.contains("a number of seconds"), "the refusal has to say what the reader needs, got: " + said);
        assertTrue(items(ess, "probe").contains("stone 1"),
                "a refused kit changed the kit the plugin serves: " + items(ess, "probe"));
    }

    @Test
    public void oneRefusedFileDoesNotStopTheOthersInAll() throws Exception {
        write(kitsFile(), "kits: [probe\n");
        write(messagesFile(), "reloadProbe=reloaded anyway\n");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "ess reload all"), "the reload command should run");
        server.getScheduler().performTicks(1L);

        assertEquals("reloaded anyway", I18n.tlLocale(Locale.ENGLISH, "reloadProbe"),
                "one unparseable file stopped the message bundle from reloading");
        assertTrue(items(ess, "probe").contains("stone 1"), "the refused kit file changed the kits anyway");
        assertTrue(plain(messages(console)).contains("was not reloaded"),
                "the report has to say which file was refused");
    }

    @Test
    public void theReportCountsWhatMovedInTheFile() throws Exception {
        write(kitsFile(), KITS_WITH_STONE_SIXTEEN);
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "ess reload kits.yml"), "the reload command should run");
        server.getScheduler().performTicks(1L);

        final String said = plain(messages(console));
        assertTrue(said.contains("kits.yml"), "the report has to name the file it reloaded, got: " + said);
        assertTrue(said.contains("1 changed"), "the report has to count the entry that moved, got: " + said);
    }

    @Test
    public void aNameNoFileHasIsReportedWithTheFilesThatExist() throws Exception {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);

        assertTrue(server.dispatchCommand(console, "ess reload nope.yml"), "the reload command should run");

        final String said = plain(messages(console));
        assertTrue(said.contains("nope.yml"), "the report has to name the file that was asked for, got: " + said);
        assertTrue(said.contains("kits.yml") && said.contains("warps"),
                "the report has to list the reloadable files, got: " + said);
    }

    private static void reload(final String id) throws Exception {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);
        assertTrue(server.dispatchCommand(console, "ess reload " + id), "the reload command should run for " + id);
        server.getScheduler().performTicks(1L);
        final String said = plain(messages(console));
        assertFalse(said.contains("was not reloaded"), "the fixture reload of " + id + " was refused: " + said);
    }

    private static List<String> items(final Essence plugin, final String kit) throws Exception {
        return new Kit(kit, plugin).getItems();
    }

    private static File kitsFile() {
        return new File(ess.getDataFolder(), "kits.yml");
    }

    private static File warpsFolder() {
        return new File(ess.getDataFolder(), "warps");
    }

    private static File warpFile(final String name) {
        return new File(warpsFolder(), name + ".yml");
    }

    private static File messagesFile() {
        final File folder = new File(ess.getDataFolder(), "messages");
        //noinspection ResultOfMethodCallIgnored
        folder.mkdirs();
        return new File(folder, "messages_en.properties");
    }

    /**
     * A warp file as {@code /setwarp} writes it, with the world swapped for the one the case means: the location lives
     * at the root of the file, which is what {@code Warps#getWarpWorld} reads.
     */
    private static String warpAt(final World world) {
        return "world: " + world.getName() + "\n"
                + "x: 10.5\n"
                + "y: 64.0\n"
                + "z: -30.5\n"
                + "yaw: 0.0\n"
                + "pitch: 0.0\n"
                + "name: probe\n";
    }

    private static void write(final File file, final String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static void drain(final MessageTarget target) {
        String next = target.nextMessage();
        while (next != null) {
            next = target.nextMessage();
        }
    }

    private static String messages(final MessageTarget target) {
        final StringBuilder said = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = target.nextMessage();
        }
        return said.toString();
    }

    private static String plain(final String text) {
        return ChatColor.stripColor(text).replaceAll("<[^>]+>", "");
    }
}
