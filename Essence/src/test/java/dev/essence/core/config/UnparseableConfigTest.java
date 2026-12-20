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
import dev.essence.core.IConf;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.config.reload.ReloadResult;
import dev.essence.legacy.api.ISettings;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockito.Mockito;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

/**
 * Pins what the startup load does with a file it cannot parse: it is left exactly where the operator put it and
 * byte-identical, the store runs on the defaults it is told about, and the console line names the file, the line and
 * what the parser expected.
 * <p>
 * The file used to be renamed {@code <file>.broken.<epoch>} instead. That was worse than it looked: the operator's
 * file vanished from the path they were editing, so their next save wrote a fresh file that looked correct and was
 * empty. A server that cannot start on a broken file must still not touch it.
 * <p>
 * A reload reads the whole plugin, so this class also pins what one broken store costs it: each store is reloaded on
 * its own, a store that throws is named and does not stop the ones behind it, and whoever ran {@code /essence reload}
 * is told the reload was incomplete rather than that it succeeded.
 * <p>
 * The plugin is loaded once for the whole class, as in {@code MailTest}, because a per-test MockBukkit load costs
 * more memory than the CI worker has.
 */
public class UnparseableConfigTest {

    private static final String VALID_CONFIG = "respawn-at-home: true\n";

    private static final String BROKEN_CONFIG = "respawn-at-home: [true\n";

    @TempDir
    static Path tempDir;

    private static Essence ess;

    private static ServerMock server;

    private static File dataConfig;

    private static String originalConfig;

    private final List<LogRecord> records = new ArrayList<>();

    private Handler handler;

    private Logger logger;

    @BeforeAll
    public static void setUpServer() throws IOException {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        dataConfig = ess.getSettings().getConfigFile();
        originalConfig = new String(Files.readAllBytes(dataConfig.toPath()), StandardCharsets.UTF_8);
        assertTrue(originalConfig.contains("respawn-at-home: false"),
                "the shipped config.yml has to hold the setting this test flips, found " + originalConfig);
    }

    @AfterAll
    public static void tearDownServer() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() throws IOException {
        Files.write(dataConfig.toPath(), originalConfig.getBytes(StandardCharsets.UTF_8));
        this.drainMessages(server.getConsoleSender());
        assertTrue(server.dispatchCommand(server.getConsoleSender(), "ess reload"),
                "the config should be reloadable from the shipped file");

        this.logger = Logger.getLogger(ess.getName());
        this.records.clear();
        this.handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                UnparseableConfigTest.this.records.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        this.logger.addHandler(this.handler);
    }

    @AfterEach
    public void tearDown() throws IOException {
        this.logger.removeHandler(this.handler);
        Files.write(dataConfig.toPath(), originalConfig.getBytes(StandardCharsets.UTF_8));
        EssenceConfiguration.flushPendingWrites();
    }

    @Test
    @DisplayName("the first read of a file that does not parse stays where it is and runs on defaults")
    public void unparseableConfigIsLeftInPlaceAndTheFirstReadRunsOnDefaults() throws IOException {
        final File file = new File(tempDir.toFile(), "startup/config.yml");
        assertTrue(file.getParentFile().mkdirs(), "the fixture needs its own folder");
        write(file, BROKEN_CONFIG);
        final byte[] brokenBytes = Files.readAllBytes(file.toPath());

        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();

        assertArrayEquals(brokenBytes, Files.readAllBytes(file.toPath()),
                file + " has to be byte-identical after a failed load");
        assertEquals(0, countBackupsOf(file), "a failed load must not add a .broken copy beside " + file);
        assertNotNull(config.getRootNode(), "a configuration always has a node, even an empty one");
        assertFalse(config.getBoolean("respawn-at-home", false),
                "the first read has no earlier value to keep, so the setting is at its default");

        final ConfigProblem problem = config.getParseProblem();
        assertNotNull(problem, "the load has to say why it could not read the file");
        assertTrue(problem.describe().contains("line "),
                "the report has to name the line the parser stopped at, got " + problem.describe());

        final String reported = plain(AdventureUtil.getAdventureFacet().miniToLegacy(
                I18n.tlLiteral("failedToParseConfigInPlace", file.toString(), problem.describe())));
        assertTrue(this.wasLogged(reported), "the console should carry the failedToParseConfigInPlace line, got "
                + this.loggedMessages());
        assertTrue(this.wasLogged("config.yml"), "the console line has to name the file, got " + this.loggedMessages());
    }

    @Test
    @DisplayName("a later read of a file that stopped parsing keeps the values of the last good load")
    public void aBrokenEditKeepsTheValuesOfTheLastGoodLoad() throws IOException {
        final File file = new File(tempDir.toFile(), "edited/config.yml");
        assertTrue(file.getParentFile().mkdirs(), "the fixture needs its own folder");
        write(file, VALID_CONFIG);
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();
        assertTrue(config.getBoolean("respawn-at-home", false), "the file that parses should be read");
        assertNull(config.getParseProblem(), "a config that parsed has no failure to report");

        write(file, BROKEN_CONFIG);
        final byte[] brokenBytes = Files.readAllBytes(file.toPath());
        config.load();

        assertTrue(config.getBoolean("respawn-at-home", false),
                "a store that had a good load must keep it rather than fall back to defaults: the server would"
                        + " otherwise run on values nobody wrote while the operator is still fixing the file");
        assertArrayEquals(brokenBytes, Files.readAllBytes(file.toPath()),
                file + " has to be byte-identical after the failed load");
        assertEquals(0, countBackupsOf(file), "a failed load must not add a .broken copy beside " + file);
        assertNotNull(config.getParseProblem(), "the load still has to report why it could not read the file");
    }

    @Test
    @DisplayName("a copy an older version left beside the file is reported and not replaced")
    public void aBackupAnOlderVersionLeftIsReportedWithoutMakingAnother() throws IOException {
        // Its own folder: the copy it expects would otherwise sit beside the file the other test breaks.
        final File folder = new File(tempDir.toFile(), "with-a-copy-an-older-version-left");
        assertTrue(folder.mkdirs(), "the fixture needs its own folder");
        final File file = new File(folder, "config.yml");
        final File legacy = new File(folder, "config.yml.broken.1700000000000");
        write(legacy, VALID_CONFIG);
        write(file, BROKEN_CONFIG);

        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();

        assertNotNull(config.getUnparseableConfigBackup(), "the copy an older version made should be reported");
        assertEquals(legacy.getName(), config.getUnparseableConfigBackup().getName(),
                "the reported copy is the one that was already there");
        assertEquals(1, countBackupsOf(file), "no second copy should be made beside " + file);
        assertTrue(this.wasLogged("config.yml.broken."), "the console has to name the copy, got "
                + this.loggedMessages());
    }

    @Test
    @DisplayName("/essence reload keeps the running settings when config.yml stops parsing")
    public void reloadKeepsTheRunningSettingsAndNamesTheBrokenFile() throws IOException {
        Files.write(dataConfig.toPath(),
                originalConfig.replace("respawn-at-home: false", "respawn-at-home: true")
                        .getBytes(StandardCharsets.UTF_8));
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        this.drainMessages(console);
        assertTrue(server.dispatchCommand(console, "ess reload"), "the reload command should run");
        assertTrue(ess.getSettings().getRespawnAtHome(), "the baseline reload should have applied the edited value");

        Files.write(dataConfig.toPath(), BROKEN_CONFIG.getBytes(StandardCharsets.UTF_8));
        final byte[] brokenBytes = Files.readAllBytes(dataConfig.toPath());
        this.drainMessages(console);

        assertTrue(server.dispatchCommand(console, "ess reload"), "the reload command should run");

        final String said = this.messages(console);
        final String plainSaid = plain(said);
        final String success = plain(I18n.tlLiteral("essenceReload", ess.getDescription().getVersion()));
        assertFalse(plainSaid.contains(success), "a reload that could not read the file must not claim success: " + said);
        assertTrue(plainSaid.contains("config.yml"), "the reply has to name the file: " + said);
        assertTrue(plainSaid.contains("line "), "the reply has to name the line: " + said);
        assertTrue(ess.getSettings().getRespawnAtHome(),
                "a reload must keep the running value instead of running the server on defaults");
        assertArrayEquals(brokenBytes, Files.readAllBytes(dataConfig.toPath()),
                dataConfig + " has to be byte-identical after a reload that could not read it");
        assertEquals(0, countBackupsOf(dataConfig), "the reload must not add a .broken copy beside " + dataConfig);
    }

    @Test
    @DisplayName("/essence reload config.yml refuses a broken file through the service and names the line")
    public void theReloadServiceRefusesAFileThatDoesNotParseAndKeepsEveryValue() throws IOException {
        Files.write(dataConfig.toPath(),
                originalConfig.replace("respawn-at-home: false", "respawn-at-home: true")
                        .getBytes(StandardCharsets.UTF_8));
        assertEquals(ReloadResult.Status.QUEUED, reloadThroughTheService().get(0).status(),
                "the edited file was refused, so the broken file below proves nothing");
        assertTrue(ess.getSettings().getRespawnAtHome(), "the edited value was not applied");

        Files.write(dataConfig.toPath(),
                originalConfig.replace("respawn-at-home: false", "respawn-at-home: [true")
                        .getBytes(StandardCharsets.UTF_8));
        final ReloadResult refused = reloadThroughTheService().get(0);

        assertEquals(ReloadResult.Status.REFUSED, refused.status(), "a config.yml that does not parse was accepted");
        assertFalse(refused.problems().isEmpty(), "the refusal has to carry the parser's reason");
        assertTrue(refused.problems().get(0).describe().contains("line "),
                "the refusal has to name the line, got: " + refused.problems().get(0).describe());
        assertTrue(ess.getSettings().getRespawnAtHome(),
                "a config.yml that does not parse changed the value the plugin runs on");
    }

    @Test
    @DisplayName("/essence reload config.yml is visible through the holder taken before it")
    public void aReloadedValueIsVisibleThroughTheHolderTakenBeforeIt() throws IOException {
        final ISettings holder = ess.getSettings();
        Files.write(dataConfig.toPath(),
                originalConfig.replace("respawn-at-home: false", "respawn-at-home: true")
                        .getBytes(StandardCharsets.UTF_8));

        assertEquals(ReloadResult.Status.QUEUED, reloadThroughTheService().get(0).status(), "the edited file was refused");

        assertSame(holder, ess.getSettings(), "the reload replaced the settings holder instead of merging into it");
        assertTrue(holder.getRespawnAtHome(),
                "the holder taken before the reload does not observe the value the reload applied");
    }

    @Test
    @DisplayName("/essence reload config.yml drops one unusable value and applies the rest")
    public void oneUnusableValueCostsOnlyItself() throws IOException {
        Files.write(dataConfig.toPath(), (originalConfig.replace("respawn-at-home: false", "respawn-at-home: true")
                + "\ncurrency-format: \"[\"\n").getBytes(StandardCharsets.UTF_8));

        assertEquals(ReloadResult.Status.QUEUED, reloadThroughTheService().get(0).status(),
                "one unusable value refused the whole file instead of costing only itself");

        assertTrue(ess.getSettings().getRespawnAtHome(), "the usable value next to an unusable one was not applied");
        assertEquals("1.50", ess.getSettings().getCurrencyFormat().format(new BigDecimal("1.5")),
                "the unusable currency pattern did not fall back to the default");
        assertTrue(this.wasLogged("currency-format") && this.wasLogged("'['"),
                "the dropped value was not reported with its key and the value seen, got " + this.loggedMessages());
    }

    @Test
    @DisplayName("/essence reload keeps going past a store that throws and names the store")
    public void aStoreThatThrowsDoesNotStopTheReload() throws IOException {
        final File kitsFile = new File(ess.getDataFolder(), "kits.yml");
        final String kitsBefore = new String(Files.readAllBytes(kitsFile.toPath()), StandardCharsets.UTF_8);
        try {
            write(kitsFile, "kits:\n  reloadproof:\n    items:\n      - stone\n");
            final RecordingStore after = new RecordingStore();
            withStores(Arrays.<IConf>asList(new ExplodingStore(), after, ess.getKits()), () -> {
                this.records.clear();
                assertDoesNotThrow(() -> ess.reload(),
                        "a store that throws out of its own reload must not take the whole reload with it");
                assertTrue(after.reloaded, "the store behind the failing one was never reloaded");
                assertTrue(ess.getKits().getKitKeys().contains("reloadproof"),
                        "the kits store behind the failing one never read the edited file, holding "
                                + ess.getKits().getKitKeys());
                assertTrue(this.wasLogged("ExplodingStore"),
                        "the console line has to name the store, got " + this.loggedMessages());
            });
        } finally {
            write(kitsFile, kitsBefore);
        }
    }

    @Test
    @DisplayName("/essence reload tells the sender the reload was incomplete instead of claiming success")
    public void theReloadCommandRefusesToClaimSuccessAfterAStoreFails() throws IOException {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        withStores(Collections.<IConf>singletonList(new ExplodingStore()), () -> {
            this.drainMessages(console);
            assertTrue(server.dispatchCommand(console, "ess reload"), "the reload command should run");

            final String said = plain(this.messages(console));
            final String success = plain(I18n.tlLiteral("essenceReload", ess.getDescription().getVersion()));
            assertFalse(said.contains(success), "an incomplete reload must not claim success: " + said);
            assertTrue(said.contains("ExplodingStore"), "the reply has to name the store that failed: " + said);
        });
    }

    @Test
    @DisplayName("a kit file that does not parse costs only itself")
    public void aMalformedKitFileCostsOnlyItself() throws IOException {
        final File kitsFolder = new File(ess.getDataFolder(), "kits");
        assertTrue(kitsFolder.isDirectory() || kitsFolder.mkdirs(), "the fixture needs the kits folder");
        final File broken = new File(kitsFolder, "aaa-broken.yml");
        final File good = new File(kitsFolder, "zzz-good.yml");
        try {
            write(broken, "kits: [unclosed\n");
            write(good, "kits:\n  folderkit:\n    items:\n      - stone\n");
            this.records.clear();

            assertDoesNotThrow(() -> ess.getKits().reloadConfig(), "one bad kit file must not abort the folder");

            assertTrue(ess.getKits().getKitKeys().contains("folderkit"),
                    "the kit beside the broken file never loaded, holding " + ess.getKits().getKitKeys());
            assertTrue(this.wasLogged("aaa-broken.yml"),
                    "the console has to name the file it could not read, got " + this.loggedMessages());
        } finally {
            Files.deleteIfExists(broken.toPath());
            Files.deleteIfExists(good.toPath());
        }
    }

    @Test
    @DisplayName("/essence reload survives a kits folder it cannot list")
    public void aKitsFolderThatCannotBeListedDoesNotAbortTheReload() throws IOException {
        final File kitsFolder = new File(ess.getDataFolder(), "kits");
        assertTrue(kitsFolder.isDirectory() || kitsFolder.mkdirs(), "the fixture needs the kits folder");
        final File good = new File(kitsFolder, "good.yml");
        write(good, "kits:\n  folderkit:\n    items:\n      - stone\n");
        ess.getKits().reloadConfig();
        assertTrue(ess.getKits().getKitKeys().contains("folderkit"), "the fixture kit did not load to begin with");

        final boolean denied = kitsFolder.setReadable(false, false) && kitsFolder.setExecutable(false, false);
        try {
            // A process running as root still lists the folder, and then this case would prove nothing.
            Assumptions.assumeTrue(denied && kitsFolder.listFiles() == null,
                    "this filesystem still lists a folder whose permissions deny it");
            assertDoesNotThrow(() -> ess.reload(), "an unlistable kits folder must not abort the reload");
        } finally {
            kitsFolder.setReadable(true, false);
            kitsFolder.setExecutable(true, false);
            Files.deleteIfExists(good.toPath());
        }
    }

    @Test
    @DisplayName("/essence reload finishes when the locale refresh throws")
    public void aThrowingLocaleRefreshDoesNotStopTheRestOfTheReload() {
        final PluginCommand reloadable = server.getPluginCommand("essence");
        assertNotNull(reloadable, "plugin.yml no longer declares /essence");
        final String refreshedUsage = AdventureUtil.getAdventureFacet().miniToLegacy(I18n.tlLiteral("essenceCommandUsage"));
        reloadable.setUsage("sentinel-usage");
        this.records.clear();

        withAThrowingLocaleRefresh(() -> assertDoesNotThrow(ess::reload,
                "a locale refresh that throws took the whole reload with it: the command descriptions and the listener "
                        + "registration behind it never ran"));

        assertEquals(refreshedUsage, reloadable.getUsage(),
                "/essence kept the usage line it had before the reload, so the command-description refresh behind the "
                        + "locale refresh never ran");
        assertTrue(ess.getReloadFailures().contains("messages"),
                "the reload did not name the bundle it could not refresh, so /essence reload can only report success: "
                        + ess.getReloadFailures());
    }

    @Test
    @DisplayName("/essence reload names the message bundle it could not refresh instead of claiming success")
    public void theReloadCommandNamesTheMessageBundleItCouldNotRefresh() {
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        withAThrowingLocaleRefresh(() -> {
            this.drainMessages(console);
            assertTrue(server.dispatchCommand(console, "ess reload"), "the reload command should run");
            final String said = plain(this.messages(console));

            assertTrue(said.contains(plain(I18n.tlLiteral("essenceReloadIncomplete", "messages"))),
                    "the sender has to be told the reload was incomplete and which part did not refresh, got " + said);
            assertFalse(said.contains(plain(I18n.tlLiteral("essenceReload", ess.getDescription().getVersion()))),
                    "a reload whose locale refresh failed must not claim success: " + said);
        });
    }

    /** Runs {@code body} with the plugin's bundle replaced by one whose locale refresh throws, and puts it back after. */
    private static void withAThrowingLocaleRefresh(final Runnable body) {
        final I18n live = i18n();
        final I18n exploding = Mockito.spy(live);
        doThrow(new IllegalStateException("this message bundle cannot be loaded")).when(exploding).updateLocale(any());
        setI18n(exploding);
        try {
            body.run();
        } finally {
            setI18n(live);
        }
    }

    private static I18n i18n() {
        try {
            final Field field = Essence.class.getDeclaredField("i18n");
            field.setAccessible(true);
            return (I18n) field.get(ess);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer keeps its message bundle in an i18n field", ex);
        }
    }

    private static void setI18n(final I18n i18n) {
        try {
            final Field field = Essence.class.getDeclaredField("i18n");
            field.setAccessible(true);
            field.set(ess, i18n);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer keeps its message bundle in an i18n field", ex);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<IConf> reloadableStores() {
        try {
            final Field field = Essence.class.getDeclaredField("confList");
            field.setAccessible(true);
            return (List<IConf>) field.get(ess);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer keeps its reloadable stores in a confList field", ex);
        }
    }

    /** Runs {@code body} with the plugin's reload list replaced, and puts the real one back afterwards. */
    private static void withStores(final List<IConf> stores, final Runnable body) {
        final List<IConf> live = reloadableStores();
        final List<IConf> original = new ArrayList<>(live);
        try {
            live.clear();
            live.addAll(stores);
            body.run();
        } finally {
            live.clear();
            live.addAll(original);
        }
    }

    /** A store whose reload throws the way an unexpected error inside a parser would. */
    private static final class ExplodingStore implements IConf {
        @Override
        public void reloadConfig() {
            throw new IllegalStateException("this store cannot be reloaded");
        }
    }

    /** A store that records whether the reload reached it. */
    private static final class RecordingStore implements IConf {
        private boolean reloaded;

        @Override
        public void reloadConfig() {
            this.reloaded = true;
        }
    }

    /** Asks the reload service for {@code config.yml} and returns the result once the tick that applies it has run. */
    private static List<ReloadResult> reloadThroughTheService() {
        final List<ReloadResult> results = new ArrayList<>();
        ess.getConfigReload().reload(Collections.singletonList("config.yml"), results::addAll);
        server.getScheduler().performTicks(1L);
        return results;
    }

    private static int countBackupsOf(final File file) {
        final File[] siblings = file.getParentFile().listFiles();
        int copies = 0;
        if (siblings != null) {
            for (final File sibling : siblings) {
                if (sibling.getName().startsWith(file.getName() + ".broken.")) {
                    copies++;
                }
            }
        }
        return copies;
    }

    private static void write(final File file, final String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private void drainMessages(final MessageTarget target) {
        String next = target.nextMessage();
        while (next != null) {
            next = target.nextMessage();
        }
    }

    private String messages(final MessageTarget target) {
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

    private boolean wasLogged(final String expected) {
        for (final LogRecord record : this.records) {
            if (record.getLevel().intValue() >= Level.WARNING.intValue() && record.getMessage() != null
                    && plain(record.getMessage()).contains(expected)) {
                return true;
            }
        }
        return false;
    }

    private String loggedMessages() {
        final StringBuilder logged = new StringBuilder();
        for (final LogRecord record : this.records) {
            logged.append(record.getLevel()).append(' ').append(record.getMessage()).append('\n');
        }
        return logged.toString();
    }
}
