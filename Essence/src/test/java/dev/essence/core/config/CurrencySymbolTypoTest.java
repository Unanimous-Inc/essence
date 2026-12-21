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
 * Pins what an operator is told when {@code currency-symbol} is not a currency symbol.
 *
 * <p>The file asks for "a currency symbol" and the parser takes one non-digit character: anything longer, or a digit,
 * is replaced by {@code $} in silence. So {@code USD} - the three letters most people reach for when they mean the
 * symbol - reverted a server's currency to a dollar sign with nothing in the log, and the operator read a config that
 * looked applied. The answer is a console line naming the value and the rule; the value is still replaced, because a
 * currency symbol must never stop a server booting.</p>
 */
public class CurrencySymbolTypoTest {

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
        assertTrue(configFile.exists(), "the file Settings reads currency-symbol from does not exist: " + configFile);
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

    /** A three-letter symbol is reported, and the server keeps the dollar it fell back to. */
    @Test
    public void aMultiCharacterSymbolIsReported() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeSymbol("USD");
            final String applied = ess.getSettings().getCurrencySymbol();
            final String reported = warnings.naming("currency-symbol");
            assertFalse(reported.isEmpty(),
                    "a config.yml reading 'currency-symbol: USD' reloaded without one line of warning and the server "
                            + "now formats money with '" + applied + "': the key documents a symbol, three letters are "
                            + "the mistake everyone makes, and nothing said the edit was ignored. Every warning this "
                            + "reload logged: " + warnings.all());
            assertTrue(reported.contains("USD"),
                    "the warning for 'currency-symbol' does not quote the value it refused, so an operator cannot tell "
                            + "which edit was dropped: " + reported);
            assertEquals("$", applied,
                    "'USD' did not leave the documented fallback in place: the point of the warning is that the value "
                            + "was replaced, so the case has to prove the replacement happened too");
        } finally {
            warnings.stop();
        }
    }

    /** A single character is accepted and stays quiet: the warning answers a mistake, not every reload. */
    @Test
    public void aSingleSymbolIsQuiet() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeSymbol("€");
            final String applied = ess.getSettings().getCurrencySymbol();
            assertTrue(warnings.naming("currency-symbol").isEmpty(),
                    "a one-character 'currency-symbol: €' was reported as wrong, so the warning fires on the shipped "
                            + "shape as well as on a mistake: " + warnings.all());
            assertEquals("€", applied,
                    "a one-character symbol was not the one applied, so this control is not witnessing the same parse "
                            + "the reported case does");
        } finally {
            warnings.stop();
        }
    }

    private static void writeSymbol(final String value) throws Exception {
        settings.getConfig().setProperty("currency-symbol", value);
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
