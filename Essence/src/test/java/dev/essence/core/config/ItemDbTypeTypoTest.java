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
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what an operator is told when {@code item-db-type} holds a word the loader does not know.
 *
 * <p>The key documents three words — {@code auto}, {@code json} and {@code csv} — and the loader treats anything that
 * is not {@code json} or {@code csv} as {@code auto}. A typo therefore read as a deliberate choice: the operator who
 * meant {@code json} got whichever database the server's version picks, and nothing said the word had been ignored.
 * {@code auto} is a real choice, not a fault, so the warning has to name the value it read and the choice it made
 * rather than imply an error, and it must stay quiet for a deliberate {@code auto}.</p>
 */
public class ItemDbTypeTypoTest {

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
        assertTrue(configFile.exists(), "the file Settings reads the policy keys from does not exist: " + configFile);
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

    /** A typo is reported, naming the word read and the choice it stands in for. */
    @Test
    public void aTypoInTheItemDbTypeIsReported() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("item-db-type", "jsom");
            final String applied = ess.getSettings().getItemDbType();
            final String reported = warnings.naming("item-db-type");
            assertFalse(reported.isEmpty(),
                    "a config.yml reading 'item-db-type: jsom' reloaded without one line of warning: the loader treats "
                            + "every word that is not json or csv as auto, so the operator believes they selected a "
                            + "database and the server picked one by version instead. Every warning this reload logged: "
                            + warnings.all());
            assertTrue(reported.contains("jsom"),
                    "the warning for 'item-db-type' does not quote the word it read, so the operator cannot tell which "
                            + "edit was ignored: " + reported);
            assertTrue(reported.contains("auto"),
                    "the warning for 'item-db-type' does not say what was chosen instead, so it reports a fault without "
                            + "an answer: " + reported);
            assertEquals("jsom", applied,
                    "the fixture did not leave the key as written, so this case is not witnessing the loader the "
                            + "warning describes");
        } finally {
            warnings.stop();
        }
    }

    /** A deliberate 'auto' is a choice, not a typo: it must stay quiet. */
    @Test
    public void aDeliberateAutoIsQuiet() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("item-db-type", "auto");
            ess.getSettings().getItemDbType();
            assertTrue(warnings.naming("item-db-type").isEmpty(),
                    "'item-db-type: auto' was reported as wrong, so the warning fires on a documented choice and an "
                            + "operator who chose it would be told they had made a mistake: " + warnings.all());
        } finally {
            warnings.stop();
        }
    }

    /** A documented database name is quiet too. */
    @Test
    public void aDocumentedDatabaseIsQuiet() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("item-db-type", "json");
            ess.getSettings().getItemDbType();
            assertTrue(warnings.naming("item-db-type").isEmpty(),
                    "'item-db-type: json' was reported as wrong, so the warning fires on the shipped set as well as on "
                            + "a mistake: " + warnings.all());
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
            if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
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
