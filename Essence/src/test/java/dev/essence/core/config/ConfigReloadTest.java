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
import dev.essence.core.Settings;
import dev.essence.core.config.reload.ConfigWatcher;
import dev.essence.core.monitoring.SentryReporter;
import io.sentry.Sentry;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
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
 *
 * <p>The file watcher is driven through its own seam — the changes it is told about carry the time they were seen —
 * so the debounce and the one-reload-per-burst rule are pinned without a case sleeping or racing a real watch.</p>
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

    /**
     * Every warning or worse this plugin logs that names Sentry, collected from the logger the plugin's own handler
     * feeds. The crash-reporting cases read it to tell "said nothing" from "said something"; nothing else here does.
     */
    private static final List<String> SENTRY_WARNINGS = Collections.synchronizedList(new ArrayList<String>());
    /** How many of those the plugin had said by the time it finished enabling, before any case wrote a config.yml. */
    private static int sentryWarningsAtLoad;

    @BeforeAll
    public static void setUp() {
        Logger.getLogger("Essence").addHandler(new Handler() {
            @Override
            public void publish(final LogRecord record) {
                if (record.getLevel().intValue() < Level.WARNING.intValue() || record.getMessage() == null) {
                    return;
                }
                if (record.getMessage().toLowerCase(Locale.ENGLISH).contains("sentry")) {
                    SENTRY_WARNINGS.add(record.getMessage());
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
        server = MockBukkit.mock();
        worldA = server.addSimpleWorld("world_a");
        worldB = server.addSimpleWorld("world_b");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        sentryWarningsAtLoad = SENTRY_WARNINGS.size();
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

    @Test
    public void theWatchListIsEmptyUntilConfigYmlNamesFiles() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        assertTrue(config.isFile(), "the plugin wrote no config.yml, so nothing here can test what the watch list holds");
        assertTrue(settings().getWatchedConfigFiles().isEmpty(),
                "the shipped config.yml watches files, so a server that never asked for it reloads on its own");
        final String shipped = new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8);
        try {
            write(config, shipped + "\nwatched-config-files:\n- kits.yml\n- messages\n");
            reload("config.yml");
            assertEquals(Arrays.asList("kits.yml", "messages"), settings().getWatchedConfigFiles(),
                    "the plugin does not read the watch list config.yml names");
        } finally {
            write(config, shipped);
            reload("config.yml");
        }
        assertTrue(settings().getWatchedConfigFiles().isEmpty(),
                "a key taken back out of config.yml left the files watched");
    }

    @Test
    public void aBurstOfWritesBecomesOneReloadAfterTheFileGoesQuiet() {
        final List<String> reloaded = new ArrayList<>();
        final ConfigWatcher watcher = new ConfigWatcher(ess, reloaded::add);
        watcher.event("kits.yml", 1_000L);
        assertTrue(watcher.drain(1_000L).isEmpty(), "the first change of a burst reloaded the file it was still writing");
        watcher.event("kits.yml", 1_500L);
        watcher.event("kits.yml", 2_600L);
        assertTrue(watcher.drain(4_000L).isEmpty(),
                "the file reloaded before the last write of the burst had settled");
        assertEquals(Collections.singletonList("kits.yml"), watcher.drain(4_600L),
                "the whole burst has to settle into exactly one reload of the file");
        assertEquals(Collections.singletonList("kits.yml"), reloaded,
                "three writes of one file reloaded it " + reloaded.size() + " times");
        assertTrue(watcher.drain(20_000L).isEmpty(), "the same change reloaded a second time");
    }

    @Test
    public void eachWatchedFileSettlesOnItsOwnLastWrite() {
        final List<String> reloaded = new ArrayList<>();
        final ConfigWatcher watcher = new ConfigWatcher(ess, reloaded::add);
        watcher.event("kits.yml", 5_000L);
        watcher.event("warps", 6_000L);
        assertEquals(Collections.singletonList("kits.yml"), watcher.drain(7_000L),
                "a file that had been quiet long enough was held back by another file's burst");
        assertEquals(Collections.singletonList("warps"), watcher.drain(8_000L),
                "the second file was not reloaded once its own last write had settled");
    }

    @Test
    public void aWatchedFileIsReloadedWithTheCountsTheCommandReports() throws Exception {
        write(kitsFile(), KITS_WITH_STONE_SIXTEEN);
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);
        final ConfigWatcher watcher = new ConfigWatcher(ess);
        final long now = System.currentTimeMillis();
        watcher.event("kits.yml", now);

        assertEquals(Collections.singletonList("kits.yml"), watcher.drain(now + ConfigWatcher.DEBOUNCE_MILLIS),
                "a file that changed was not reloaded once it had settled");
        server.getScheduler().performTicks(1L);

        assertTrue(items(ess, "probe").contains("stone 16"),
                "the reloaded file's amount is not the one the plugin serves: " + items(ess, "probe"));
        final String said = plain(messages(console));
        assertTrue(said.contains("kits.yml") && said.contains("1 changed"),
                "a watcher reload has to name the file and count what moved, got: " + said);
    }

    @Test
    public void aBrokenWatchedFileIsRefusedAndTheRunningValuesStay() throws Exception {
        write(kitsFile(), "kits: [probe\n");
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);
        final ConfigWatcher watcher = new ConfigWatcher(ess);
        final long now = System.currentTimeMillis();
        watcher.event("kits.yml", now);

        assertEquals(Collections.singletonList("kits.yml"), watcher.drain(now + ConfigWatcher.DEBOUNCE_MILLIS),
                "a file that changed was not looked at once it had settled");
        server.getScheduler().performTicks(1L);

        final String said = plain(messages(console));
        assertTrue(said.contains("kits.yml") && said.contains("was not reloaded"),
                "a refused watched file has to say so once, naming it, got: " + said);
        assertTrue(items(ess, "probe").contains("stone 1"),
                "a refused watch reload changed the kits the plugin serves: " + items(ess, "probe"));
    }

    @Test
    public void theWatcherStartsOnlyForNamedFilesAndStopsCleanly() throws Exception {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drain(console);
        final ConfigWatcher watcher = new ConfigWatcher(ess);
        try {
            assertFalse(watcher.start(Collections.<String>emptyList()), "an empty watch list started a watcher");
            assertFalse(watcher.isRunning(), "a watcher with nothing to watch is running");
            assertFalse(watcher.start(Collections.singletonList("nope.yml")),
                    "a name no reloadable file has started a watcher");
            assertFalse(watcher.isRunning(), "a watcher with nothing to watch is running");
            final String unknown = plain(messages(console));
            assertTrue(unknown.contains("nope.yml") && unknown.contains("kits.yml"),
                    "the line for a name no file has must name it and the files that exist, got: " + unknown);
            assertFalse(watcher.start(Collections.singletonList("homes")),
                    "the userdata the plugin writes itself was watched");
            assertTrue(plain(messages(console)).contains("homes"),
                    "refusing a file the plugin writes itself has to say so once, naming it");

            assertTrue(watcher.start(Collections.singletonList("kits.yml")), "a named file did not start a watcher");
            assertTrue(watcher.isRunning(), "a start that succeeded reports not running");
            assertEquals(Collections.singletonList("kits.yml"), watcher.watching(),
                    "the watcher is not watching the file it was started for");
            assertTrue(watcher.start(Arrays.asList("kits.yml", "warps")), "a second start with two files did not run");
            assertEquals(Arrays.asList("kits.yml", "warps"), watcher.watching(),
                    "starting again added a second watch instead of replacing the first");
        } finally {
            watcher.stop();
        }
        assertFalse(watcher.isRunning(), "the watcher kept running after it was stopped");
        assertTrue(watcher.watching().isEmpty(), "a stopped watcher still lists files it is not watching");
    }

    @Test
    public void anEmptySentryDsnStartsNoClientAndSaysNothing() throws Exception {
        assertEquals(0, sentryWarningsAtLoad,
                "loading the plugin with the shipped, empty sentry.dsn logged " + SENTRY_WARNINGS);
        assertFalse(SentryReporter.isActive(), "the plugin started a Sentry client with sentry.dsn empty");
        assertFalse(Sentry.isEnabled(), "the plugin initialised the Sentry SDK with sentry.dsn empty");
        assertFalse(new File(ess.getDataFolder(), "install-id.txt").isFile(),
                "the reporter wrote an install id, so it ran although sentry.dsn is empty");

        final int before = SENTRY_WARNINGS.size();
        reload("config.yml");

        assertFalse(SentryReporter.isActive(), "a reload with sentry.dsn empty started a client");
        assertFalse(Sentry.isEnabled(), "a reload with sentry.dsn empty initialised the Sentry SDK");
        assertEquals(before, SENTRY_WARNINGS.size(),
                "a reload with sentry.dsn empty logged " + SENTRY_WARNINGS.subList(before, SENTRY_WARNINGS.size()));
        assertTrue(ess.isEnabled(), "a reload with sentry.dsn empty left the plugin disabled");
    }

    @Test
    public void anUnparseableSentryDsnWarnsOnceAndLeavesThePluginWorking() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        assertTrue(config.isFile(), "the plugin wrote no config.yml, so nothing here can set sentry.dsn");
        final String shipped = text(config);
        final int before = SENTRY_WARNINGS.size();
        try {
            write(config, withSentryDsn(shipped, "not a dsn"));
            reload("config.yml");

            assertEquals(before + 1, SENTRY_WARNINGS.size(),
                    "an unparseable sentry.dsn has to be one warning line, got " + SENTRY_WARNINGS);
            assertTrue(SENTRY_WARNINGS.get(before).contains("sentry.dsn"),
                    "the warning has to name the key it refuses, got: " + SENTRY_WARNINGS.get(before));
            assertFalse(SentryReporter.isActive(), "an unparseable sentry.dsn started a client");
            assertFalse(Sentry.isEnabled(), "an unparseable sentry.dsn initialised the Sentry SDK");
            assertTrue(ess.isEnabled(), "an unparseable sentry.dsn left the plugin disabled");

            reload("config.yml");
            assertEquals(before + 1, SENTRY_WARNINGS.size(),
                    "the same unparseable sentry.dsn warned again on the next reload: " + SENTRY_WARNINGS);
        } finally {
            write(config, shipped);
        }

        reload("config.yml");
        assertFalse(SentryReporter.isActive(), "taking sentry.dsn back out left a client running");
        assertTrue(ess.isEnabled(), "taking sentry.dsn back out left the plugin disabled");
    }

    @Test
    public void aDsnInConfigYmlStartsTheClientOnReloadAndRemovingItStopsIt() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        assertTrue(config.isFile(), "the plugin wrote no config.yml, so nothing here can set sentry.dsn");
        final String shipped = text(config);
        try {
            // A DSN that parses, pointed at a host nothing answers for: starting the client never opens a connection,
            // and no case here captures an event, so nothing is sent anywhere.
            write(config, withSentryDsn(shipped, "https://0123456789abcdef@example.invalid/1"));
            reload("config.yml");

            assertTrue(SentryReporter.isActive(), "a reload with a DSN set left the reporter off");
            assertTrue(Sentry.isEnabled(), "a reload with a DSN set did not initialise the Sentry SDK");

            write(config, shipped);
            reload("config.yml");

            assertFalse(SentryReporter.isActive(), "emptying sentry.dsn left the reporter running");
            assertFalse(Sentry.isEnabled(), "emptying sentry.dsn left the Sentry SDK initialised");
        } finally {
            write(config, shipped);
            reload("config.yml");
        }
    }

    private static Settings settings() {
        return (Settings) ess.getSettings();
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

    private static String text(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * The shipped config.yml with {@code sentry.dsn} set to one value, built line by line so a case cannot silently
     * edit a key that is not there: a missing line fails the case instead of writing nothing.
     */
    private static String withSentryDsn(final String config, final String dsn) {
        final String[] lines = config.split("\n", -1);
        int replaced = 0;
        for (int line = 0; line < lines.length; line++) {
            if (lines[line].startsWith("  dsn:")) {
                lines[line] = "  dsn: \"" + dsn + "\"";
                replaced++;
            }
        }
        assertEquals(1, replaced, "config.yml no longer holds one sentry.dsn line, so no case here can set it");
        return String.join("\n", lines);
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
