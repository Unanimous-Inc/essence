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
import dev.essence.core.TestTeardown;
import dev.essence.core.I18n;
import dev.essence.core.Kit;
import dev.essence.core.Settings;
import dev.essence.core.config.reload.ConfigWatcher;
import dev.essence.core.monitoring.SentryReporter;
import io.sentry.Sentry;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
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
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
     * config.yml exactly as the plugin wrote it at load. The crash-reporting cases each put this back before they
     * start, so none of them depends on what the one before it did to the file - a case that ran first and was
     * refused part-way through would otherwise leave its own edit behind for the next.
     */
    private static String shippedConfig;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        worldA = server.addSimpleWorld("world_a");
        worldB = server.addSimpleWorld("world_b");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        shippedConfig = text(new File(ess.getDataFolder(), "config.yml"));
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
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
    public void aBadModuleSettingIsRefusedAndTheRunningValueStays() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        final String shipped = text(config);
        try {
            final YamlConfiguration yaml = YamlConfiguration.loadConfiguration(config);
            yaml.set("holograms.max-lines", 7);
            yaml.save(config);
            reload("config.yml");
            assertEquals(7, ess.getHolograms().maxLines(), "the valid holograms.max-lines did not apply");

            yaml.set("holograms.max-lines", 0);
            yaml.save(config);
            final ConsoleCommandSenderMock console = server.getConsoleSender();
            drain(console);
            assertTrue(server.dispatchCommand(console, "ess reload config.yml"),
                    "the reload command did not run for a bad module setting");
            server.getScheduler().performTicks(1L);
            final String said = plain(messages(console));
            assertTrue(said.contains("holograms.max-lines"),
                    "the refusal did not name the bad module setting: [" + said + "]");
            assertEquals(7, ess.getHolograms().maxLines(),
                    "a refused holograms.max-lines changed the running value");
        } finally {
            write(config, shipped);
            reload("config.yml");
        }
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
    public void theShippedDefaultsSendNothing() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        assertTrue(config.isFile(), "the plugin wrote no config.yml, so nothing here can read the shipped defaults");
        restoreShippedConfig();
        final String shipped = text(config);
        assertTrue(shipped.contains("enabled: false"),
                "the shipped config.yml no longer turns crash reporting off: " + sentrySection(shipped));
        assertTrue(shipped.contains("dsn: \"\""),
                "the shipped config.yml carries a DSN, so a server would send reports without being asked: "
                        + sentrySection(shipped));
        assertFalse(settings().isSentryEnabled(), "the shipped config.yml reads as crash reporting on");
        assertTrue(settings().getSentryDsn().isEmpty(), "the shipped config.yml reads as carrying a DSN");
        assertFalse(SentryReporter.isActive(), "a Sentry client is running with the shipped defaults");
        assertFalse(Sentry.isEnabled(), "the Sentry SDK is initialised with the shipped defaults");
        assertFalse(new File(ess.getDataFolder(), "install-id.txt").isFile(),
                "the reporter wrote an install id with the shipped defaults");

        reload("config.yml");

        assertFalse(SentryReporter.isActive(), "a reload of the shipped defaults started a Sentry client");
        assertFalse(Sentry.isEnabled(), "a reload of the shipped defaults initialised the Sentry SDK");
    }

    @Test
    public void aValidDsnStartsNoClientWhileTesting() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        assertTrue(config.isFile(), "the plugin wrote no config.yml, so nothing here can set sentry.dsn");
        restoreShippedConfig();
        final String shipped = text(config);
        try {
            write(config, withSentry(withSentry(shipped, "enabled", "true"),
                    "dsn", "\"https://0123456789abcdef@example.invalid/1\""));
            reload("config.yml");

            assertTrue(settings().isSentryEnabled(), "the fixture did not turn reporting on, so it proves nothing");
            assertFalse(settings().getSentryDsn().isEmpty(), "the fixture DSN was not read, so it proves nothing");
            assertFalse(SentryReporter.isActive(), "a valid DSN started a client while testing");
            assertFalse(Sentry.isEnabled(), "a valid DSN initialised the Sentry SDK while testing");
            assertFalse(new File(ess.getDataFolder(), "install-id.txt").isFile(),
                    "a valid DSN while testing ran the reporter far enough to write an install id");
            assertTrue(ess.isEnabled(), "a valid DSN while testing left the plugin disabled");
        } finally {
            write(config, shipped);
        }
    }

    @Test
    public void aGoodDsnWithReportingOffSendsNothing() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        assertTrue(config.isFile(), "the plugin wrote no config.yml, so nothing here can set sentry.dsn");
        restoreShippedConfig();
        final String shipped = text(config);
        try {
            write(config, withSentry(withSentry(shipped, "enabled", "false"),
                    "dsn", "\"https://0123456789abcdef@example.invalid/1\""));

            reload("config.yml");

            assertFalse(settings().isSentryEnabled(), "the reload did not leave sentry.enabled off");
            assertFalse(settings().getSentryDsn().isEmpty(), "the fixture DSN was not read, so this case proves nothing");
            assertFalse(SentryReporter.isActive(), "sentry.enabled: false started a client anyway");
            assertFalse(Sentry.isEnabled(), "sentry.enabled: false initialised the Sentry SDK");
            assertFalse(new File(ess.getDataFolder(), "install-id.txt").isFile(),
                    "sentry.enabled: false ran the reporter far enough to write an install id");
            assertTrue(ess.isEnabled(), "sentry.enabled: false left the plugin disabled");
        } finally {
            write(config, shipped);
        }
    }

    @Test
    public void anUnparseableDsnIsOneWarningAndThePluginCarriesOn() throws Exception {
        final File config = new File(ess.getDataFolder(), "config.yml");
        assertTrue(config.isFile(), "the plugin wrote no config.yml, so nothing here can set sentry.dsn");
        restoreShippedConfig();
        final String shipped = text(config);
        final String version = ess.getDescription().getVersion();
        try {
            // The reporter answers with the reason it logged, so exactly one warning is one non-null answer.
            assertEquals("it is not a URL", SentryReporter.configure(ess, true, "not a dsn", version),
                    "an unparseable sentry.dsn did not report the reason it was refused");
            assertNull(SentryReporter.configure(ess, true, "not a dsn", version),
                    "the same unparseable sentry.dsn warned a second time");

            write(config, withSentry(withSentry(shipped, "enabled", "true"), "dsn", "\"not a dsn\""));
            reload("config.yml");

            assertFalse(SentryReporter.isActive(), "an unparseable sentry.dsn started a client");
            assertFalse(Sentry.isEnabled(), "an unparseable sentry.dsn initialised the Sentry SDK");
            assertFalse(new File(ess.getDataFolder(), "install-id.txt").isFile(),
                    "an unparseable sentry.dsn ran the reporter far enough to write an install id");
            assertTrue(ess.isEnabled(), "an unparseable sentry.dsn left the plugin disabled");
        } finally {
            write(config, shipped);
            reload("config.yml");
            assertFalse(SentryReporter.isActive(), "removing the DSN left a client running");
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

    /**
     * Puts config.yml back to what the plugin wrote at load and applies it, so a case starts from the same file
     * whatever the cases before it did.
     */
    private static void restoreShippedConfig() throws Exception {
        write(new File(ess.getDataFolder(), "config.yml"), shippedConfig);
        reload("config.yml");
    }

    private static String text(final File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    /**
     * The {@code sentry} section of a config.yml, for a refusal that has to show what the file actually holds.
     */
    private static String sentrySection(final String config) {
        final StringBuilder section = new StringBuilder("<no sentry section>");
        int start = -1;
        final String[] lines = config.split("\n", -1);
        for (int line = 0; line < lines.length; line++) {
            if ("sentry:".equals(lines[line].trim())) {
                start = line;
                section.setLength(0);
                section.append(lines[line]);
            } else if (start >= 0 && !lines[line].isEmpty() && !lines[line].startsWith(" ")) {
                break;
            } else if (start >= 0) {
                section.append('|').append(lines[line]);
            }
        }
        return section.toString();
    }

    /**
     * The shipped config.yml with one key of its {@code sentry} section set to one value, built line by line inside
     * that section only, so the case cannot silently write a key that is not there or a key of the same name under
     * another section - the metrics section has an {@code enabled} of its own.
     */
    private static String withSentry(final String config, final String key, final String value) {
        final String[] lines = config.split("\n", -1);
        int section = -1;
        for (int line = 0; line < lines.length && section < 0; line++) {
            if ("sentry:".equals(lines[line].trim())) {
                section = line;
            }
        }
        assertTrue(section >= 0, "config.yml no longer carries a sentry: section, so no case here can set " + key);
        int replaced = 0;
        for (int line = section + 1; line < lines.length && lines[line].startsWith(" "); line++) {
            if (lines[line].trim().startsWith(key + ":")) {
                lines[line] = "  " + key + ": " + value;
                replaced++;
            }
        }
        assertEquals(1, replaced, "config.yml no longer holds one sentry." + key + " line, so no case here can set it");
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
