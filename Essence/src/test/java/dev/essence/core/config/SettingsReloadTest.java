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
import dev.essence.core.config.reload.ConfigReloadService;
import dev.essence.core.config.reload.ReloadResult;
import dev.essence.legacy.api.ISettings;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /essence reload config.yml}: the one file whose reload is a merge into the live holder rather than a snapshot.
 *
 * <p>Three risks, one case each. A file that does not parse keeps every running value and names the line. A file that
 * parses is visible through the same {@link ISettings} reference taken before the reload — the holder is merged, not
 * replaced. And one value no reader can use costs only itself: the rest of the file is applied and the bad key falls
 * back to its default with one line naming it.</p>
 *
 * <p>The plugin is loaded once for the whole class, as in {@code ConfigReloadTest}; every case writes the file it
 * needs from the shipped template before it reloads.</p>
 */
public class SettingsReloadTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;
    private static File configFile;
    private static String originalConfig;

    private final List<LogRecord> records = new ArrayList<>();
    private Handler handler;
    private Logger logger;

    @BeforeAll
    public static void setUp() throws IOException {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("settings_world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        configFile = ess.getSettings().getConfigFile();
        originalConfig = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
        assertTrue(originalConfig.contains("respawn-at-home: false"),
                "the shipped config.yml has to hold the setting these cases flip, found " + configFile);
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
    public void applyTheShippedFile() throws IOException {
        write(originalConfig);
        assertEquals(ReloadResult.Status.QUEUED, reload().get(0).status(),
                "the shipped config.yml was refused, so no case here reloads the file it names");
        assertFalse(ess.getSettings().getRespawnAtHome(),
                "the fixture file did not load its respawn-at-home setting, so this case proves nothing");

        this.logger = Logger.getLogger(ess.getName());
        this.records.clear();
        this.handler = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                SettingsReloadTest.this.records.add(record);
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

    @org.junit.jupiter.api.AfterEach
    public void removeTheLogHandler() {
        if (this.logger != null && this.handler != null) {
            this.logger.removeHandler(this.handler);
        }
    }

    @Test
    public void aFileThatDoesNotParseKeepsEveryRunningValueAndNamesTheLine() throws Exception {
        write(originalConfig.replace("respawn-at-home: false", "respawn-at-home: true"));
        assertEquals(ReloadResult.Status.QUEUED, reload().get(0).status(), "the edited file was refused");
        assertTrue(ess.getSettings().getRespawnAtHome(), "the edited value was not applied, so the broken file below proves nothing");

        write(originalConfig.replace("respawn-at-home: false", "respawn-at-home: [true"));
        final ReloadResult refused = reload().get(0);

        assertEquals(ReloadResult.Status.REFUSED, refused.status(), "a config.yml that does not parse was accepted");
        assertFalse(refused.problems().isEmpty(), "the refusal has to carry the parser's reason");
        assertTrue(refused.problems().get(0).describe().contains("line "),
                "the refusal has to name the line, got: " + refused.problems().get(0).describe());
        assertTrue(ess.getSettings().getRespawnAtHome(),
                "a config.yml that does not parse changed the value the plugin runs on");
    }

    @Test
    public void aReloadedValueIsVisibleThroughTheHolderTakenBeforeIt() throws Exception {
        final ISettings holder = ess.getSettings();
        write(originalConfig.replace("respawn-at-home: false", "respawn-at-home: true"));

        assertEquals(ReloadResult.Status.QUEUED, reload().get(0).status(), "the edited file was refused");

        assertSame(holder, ess.getSettings(), "the reload replaced the settings holder instead of merging into it");
        assertTrue(holder.getRespawnAtHome(),
                "the holder taken before the reload does not observe the value the reload applied");
    }

    @Test
    public void oneUnusableValueCostsOnlyItself() throws Exception {
        write(originalConfig.replace("respawn-at-home: false", "respawn-at-home: true")
                + "\ncurrency-format: \"[\"\n");

        assertEquals(ReloadResult.Status.QUEUED, reload().get(0).status(),
                "one unusable value refused the whole file instead of costing only itself");

        assertTrue(ess.getSettings().getRespawnAtHome(),
                "the usable value next to an unusable one was not applied");
        assertEquals("1.50", ess.getSettings().getCurrencyFormat().format(new BigDecimal("1.5")),
                "the unusable currency pattern did not fall back to the default");
        assertTrue(this.said("currency-format") && this.said("\"[\""),
                "the dropped value was not reported with its key and the value seen, got "
                        + this.loggedMessages());
    }

    private boolean said(final String text) {
        for (final LogRecord record : this.records) {
            if (record.getMessage() != null && record.getMessage().contains(text)) {
                return true;
            }
        }
        return false;
    }

    private String loggedMessages() {
        final StringBuilder said = new StringBuilder();
        for (final LogRecord record : this.records) {
            said.append(record.getLevel()).append(' ').append(record.getMessage()).append('\n');
        }
        return said.toString();
    }

    /**
     * Asks for {@code config.yml} to be reloaded through the service and returns the results once it has reported.
     *
     * @return the one result the service produced
     */
    private static List<ReloadResult> reload() {
        final List<ReloadResult> results = new ArrayList<>();
        final ConfigReloadService service = ess.getConfigReload();
        service.reload(Collections.singletonList("config.yml"), results::addAll);
        server.getScheduler().performTicks(1L);
        return results;
    }

    private static void write(final String content) throws IOException {
        Files.write(configFile.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }
}
