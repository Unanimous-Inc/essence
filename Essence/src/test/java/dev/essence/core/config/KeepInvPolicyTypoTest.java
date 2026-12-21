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
import dev.essence.core.ISettings;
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
 * Pins what an operator is told when a keep-inventory policy key holds a word the parser does not know.
 *
 * <p>{@code vanishing-items-policy} and {@code binding-items-policy} each document three words — {@code keep}, {@code
 * drop}, {@code delete} — and the parser's {@code catch (IllegalArgumentException)} returns {@code KEEP}. So a typo
 * read as a server that had accepted the edit: an operator who meant {@code delete} kept the item and nothing said the
 * word had been ignored. The answer is a console line naming the key, the word read and the three it accepts; the
 * policy stays {@code keep}, because a config must never stop a server booting.</p>
 */
public class KeepInvPolicyTypoTest {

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

    /** A typo in the vanishing policy is reported, and the item is still kept. */
    @Test
    public void aTypoInTheVanishingPolicyIsReported() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("vanishing-items-policy", "dlete");
            final ISettings.KeepInvPolicy applied = ess.getSettings().getVanishingItemsPolicy();
            final String reported = warnings.naming("vanishing-items-policy");
            assertFalse(reported.isEmpty(),
                    "a config.yml reading 'vanishing-items-policy: dlete' reloaded without one line of warning and the "
                            + "server still keeps cursed items: the operator meant delete, the word was ignored, and "
                            + "nothing said so. Every warning this reload logged: " + warnings.all());
            assertTrue(reported.contains("dlete"),
                    "the warning for 'vanishing-items-policy' does not quote the word it read, so the operator cannot "
                            + "tell which edit was ignored: " + reported);
            assertTrue(reported.contains("delete"),
                    "the warning for 'vanishing-items-policy' does not name the words it accepts: " + reported);
            assertEquals(ISettings.KeepInvPolicy.KEEP, applied,
                    "an unreadable 'vanishing-items-policy' did not keep the documented fallback, so the warning would "
                            + "describe a server that no longer matches the file");
        } finally {
            warnings.stop();
        }
    }

    /** The same for the binding policy, which shares the parse. */
    @Test
    public void aTypoInTheBindingPolicyIsReported() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("binding-items-policy", "dlete");
            final ISettings.KeepInvPolicy applied = ess.getSettings().getBindingItemsPolicy();
            final String reported = warnings.naming("binding-items-policy");
            assertFalse(reported.isEmpty(),
                    "a config.yml reading 'binding-items-policy: dlete' reloaded without one line of warning and the "
                            + "server still keeps bound items: the word was ignored in silence. Every warning this "
                            + "reload logged: " + warnings.all());
            assertTrue(reported.contains("dlete"),
                    "the warning for 'binding-items-policy' does not quote the word it read: " + reported);
            assertEquals(ISettings.KeepInvPolicy.KEEP, applied,
                    "an unreadable 'binding-items-policy' did not keep the documented fallback");
        } finally {
            warnings.stop();
        }
    }

    /** A documented word is quiet and takes effect: the warning answers a typo, not every reload. */
    @Test
    public void aDocumentedPolicyIsQuiet() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("vanishing-items-policy", "delete");
            final ISettings.KeepInvPolicy applied = ess.getSettings().getVanishingItemsPolicy();
            assertTrue(warnings.naming("vanishing-items-policy").isEmpty(),
                    "a documented 'vanishing-items-policy: delete' was reported as wrong, so the warning fires on the "
                            + "shipped shape as well as on a mistake: " + warnings.all());
            assertEquals(ISettings.KeepInvPolicy.DELETE, applied,
                    "'delete' did not select DELETE, so this control is not witnessing the same parse the reported case "
                            + "does");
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
