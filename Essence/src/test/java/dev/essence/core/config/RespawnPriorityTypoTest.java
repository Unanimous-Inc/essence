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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import org.bukkit.event.EventPriority;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what an operator is told when a priority key holds a word the parser does not know.
 *
 * <p>{@code respawn-listener-priority} and {@code spawn-join-listener-priority} each document a closed set - {@code
 * none}, {@code lowest}, {@code low}, {@code normal}, {@code high}, {@code highest} - and {@code Settings#getPriority}
 * compares six literals before it falls through to {@code EventPriority#NORMAL}. A typo therefore reads as a server
 * that accepted the edit and quietly ran at the default: the file ships {@code high}, and {@code hihg} inverts the
 * operator's ordering against every other plugin listening for respawns with nothing in the log to say so.</p>
 *
 * <p>No player is involved, so the answer is a console line naming the key, the word that was read and the set it
 * accepts - and the default kept, because a typo in a config must never stop a server booting.</p>
 */
public class RespawnPriorityTypoTest {

    private static ServerMock server;
    private static Essence ess;
    private static Settings settings;
    private static File configFile;
    private static String originalConfig;

    @BeforeAll
    public static void setUp() throws Exception {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        settings = (Settings) ess.getSettings();
        configFile = settings.getConfigFile();
        assertTrue(configFile.exists(), "the file Settings reads the priority keys from does not exist: " + configFile);
        originalConfig = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void restoreConfig() throws Exception {
        Files.write(configFile.toPath(), originalConfig.getBytes(StandardCharsets.UTF_8));
        EssenceConfiguration.flushPendingWrites();
        settings.reloadConfig();
    }

    /** A typo in the respawn priority is reported, and the server still runs at the default. */
    @Test
    public void aTypoInTheRespawnPriorityIsReported() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("respawn-listener-priority", "hihg");
            // The getter is the parser: reading it is what asks for the priority, so the warning can only be quoted
            // after it has been called once.
            final EventPriority parsed = ess.getSettings().getRespawnPriority();
            final String reported = warnings.naming("respawn-listener-priority");
            assertFalse(reported.isEmpty(),
                    "a config.yml reading 'respawn-listener-priority: hihg' reloaded without one line of warning: the "
                            + "parser fell through to 'normal' and the operator sees a server that accepted the edit, "
                            + "so the ordering against every other respawn listener is inverted and nothing says so. "
                            + "Every warning this reload logged: " + warnings.all());
            assertTrue(reported.contains("hihg"),
                    "the warning for 'respawn-listener-priority' does not quote the word it read, so an operator cannot "
                            + "see which edit was rejected: " + reported);
            assertTrue(reported.contains("highest"),
                    "the warning for 'respawn-listener-priority' does not name the words it accepts, so the operator is "
                            + "told their value is wrong without being told what to write instead: " + reported);
            assertEquals(EventPriority.NORMAL, parsed,
                    "an unreadable 'respawn-listener-priority' did not keep the documented default: a typo in a config "
                            + "must never change what the server does beyond the fallback");
        } finally {
            warnings.stop();
        }
    }

    /** The same for the spawn-join key, which shares the parser. */
    @Test
    public void aTypoInTheSpawnJoinPriorityIsReported() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("spawn-join-listener-priority", "hihg");
            final EventPriority parsed = ess.getSettings().getSpawnJoinPriority();
            final String reported = warnings.naming("spawn-join-listener-priority");
            assertFalse(reported.isEmpty(),
                    "a config.yml reading 'spawn-join-listener-priority: hihg' reloaded without one line of warning: "
                            + "the typo reads as a server that accepted the edit, and the spawn-on-join listener runs at "
                            + "the default ordering instead. Every warning this reload logged: " + warnings.all());
            assertTrue(reported.contains("hihg"),
                    "the warning for 'spawn-join-listener-priority' does not quote the word it read: " + reported);
            assertEquals(EventPriority.NORMAL, parsed,
                    "an unreadable 'spawn-join-listener-priority' did not keep the documented default");
        } finally {
            warnings.stop();
        }
    }

    /** A word from the documented set is not reported: the warning answers a typo, not every reload. */
    @Test
    public void aDocumentedPriorityIsQuiet() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("respawn-listener-priority", "lowest");
            final EventPriority parsed = ess.getSettings().getRespawnPriority();

            assertTrue(warnings.naming("respawn-listener-priority").isEmpty(),
                    "a documented 'respawn-listener-priority: lowest' was reported as wrong, so the warning fires on "
                            + "every reload rather than on a typo: " + warnings.all());
            assertEquals(EventPriority.LOWEST, parsed,
                    "'lowest' did not select the lowest priority: the parse, not the warning, is what this control is");
        } finally {
            warnings.stop();
        }
    }

    private static void writeKey(final String key, final String value) throws Exception {
        settings.getConfig().setProperty(key, value);
        settings.getConfig().writeNow();
        settings.reloadConfig();
    }

    private static RecordingWarnings watch() {
        final RecordingWarnings warnings = new RecordingWarnings();
        Logger.getLogger(ess.getName()).addHandler(warnings);
        return warnings;
    }

    /** Collects the warnings one reload logs, so a case can quote them instead of asserting on their absence. */
    private static final class RecordingWarnings extends Handler {

        private final List<String> records = new ArrayList<>();

        @Override
        public void publish(final LogRecord record) {
            if (record.getLevel().intValue() >= java.util.logging.Level.WARNING.intValue()) {
                this.records.add(record.getMessage());
            }
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() {
        }

        private String naming(final String key) {
            for (final String record : this.records) {
                if (record.contains(key)) {
                    return record;
                }
            }
            return "";
        }

        private List<String> all() {
            return this.records;
        }

        private void stop() {
            Logger.getLogger(ess.getName()).removeHandler(this);
        }
    }
}
