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
import org.bukkit.ChatColor;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what an operator is told when {@code ops-name-color} is not a colour.
 *
 * <p>The file asks for "a color code between 0-9 or a-f", or {@code none}, or a hex colour; the parser tries a hex
 * value, then a {@code ChatColor} name, then a single colour character, and returns {@code null} when none of them
 * match. {@code null} means operators' names are not coloured at all, and nothing said so: an operator who typed
 * {@code gg} - the first letters past the documented range - read a config that looked applied while every op name
 * went plain. The answer is a console line naming the value; the colour stays unset, because a config must never stop
 * a server booting.</p>
 */
public class OpsNameColorTypoTest {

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

    /** A code outside the documented range is reported, and no colour is applied. */
    @Test
    public void anUnknownColourIsReported() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("ops-name-color", "gg");
            final String applied = ess.getSettings().getOperatorColor();
            final String reported = warnings.naming("ops-name-color");
            assertFalse(reported.isEmpty(),
                    "a config.yml reading 'ops-name-color: gg' reloaded without one line of warning and operators' names "
                            + "are now uncoloured: the file documents 0-9 and a-f, 'gg' is the first thing past that "
                            + "range, and nothing said the value had been dropped. Every warning this reload logged: "
                            + warnings.all());
            assertTrue(reported.contains("gg"),
                    "the warning for 'ops-name-color' does not quote the value it refused, so the operator cannot tell "
                            + "which edit was ignored: " + reported);
            assertNull(applied,
                    "an unreadable 'ops-name-color' did not leave ops' names uncoloured, so the warning describes a "
                            + "server that no longer matches the file");
        } finally {
            warnings.stop();
        }
    }

    /** A documented code is quiet and applied. */
    @Test
    public void aDocumentedCodeIsQuiet() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("ops-name-color", "4");
            final String applied = ess.getSettings().getOperatorColor();
            assertTrue(warnings.naming("ops-name-color").isEmpty(),
                    "a documented 'ops-name-color: 4' was reported as wrong, so the warning fires on the shipped shape "
                            + "as well as on a mistake: " + warnings.all());
            assertEquals(ChatColor.DARK_RED.toString(), applied,
                    "'4' did not apply the colour code it names, so this control is not witnessing the same parse the "
                            + "reported case does");
        } finally {
            warnings.stop();
        }
    }

    /** 'none' is the documented way to switch the colour off, and stays quiet. */
    @Test
    public void theDocumentedOffValueIsQuiet() throws Exception {
        final RecordingWarnings warnings = watch();
        try {
            writeKey("ops-name-color", "none");
            final String applied = ess.getSettings().getOperatorColor();
            assertTrue(warnings.naming("ops-name-color").isEmpty(),
                    "'ops-name-color: none' was reported as wrong, so the warning fires on the documented way to turn "
                            + "the colour off: " + warnings.all());
            assertNull(applied,
                    "'none' did not leave ops' names uncoloured: the documented off value must stay off");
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
