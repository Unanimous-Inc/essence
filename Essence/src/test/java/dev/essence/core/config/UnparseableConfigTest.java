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
import dev.essence.core.adventure.AdventureUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.bukkit.ChatColor;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what happens when {@code config.yml} will not parse: the unreadable file is set aside, the settings fall back
 * to their defaults instead of the values of the last good load, and both the console line and {@code /ess reload}
 * name the file, name the copy and say the server runs on defaults, rather than reporting a successful reload.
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

    private final List<LogRecord> records = new ArrayList<>();

    private Handler handler;

    private Logger logger;

    @BeforeAll
    public static void setUpServer() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDownServer() {
        MockBukkit.unmock();
    }

    @BeforeEach
    public void setUp() {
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
    public void tearDown() {
        this.logger.removeHandler(this.handler);
    }

    @Test
    public void unparseableConfigIsSetAsideAndTheSettingsFallBackToDefaults() throws IOException {
        final File file = new File(tempDir.toFile(), "config.yml");
        write(file, VALID_CONFIG);
        final EssenceConfiguration config = new EssenceConfiguration(file);
        config.load();
        assertTrue(config.getBoolean("respawn-at-home", false), "the file that parses should be read");
        assertNull(config.getUnparseableConfigBackup(), "a config that parsed has no copy to report");

        write(file, BROKEN_CONFIG);
        config.load();

        final File backup = config.getUnparseableConfigBackup();
        assertNotNull(backup, "the load has to say where the unreadable file went");
        assertTrue(backup.isFile(), backup + " should hold the unreadable file");
        assertFalse(file.exists(), "the unreadable file should have been moved out of the way");
        assertFalse(config.getBoolean("respawn-at-home", false),
                "the setting should be back at its default, not the value of the last good load");

        final String reported = plain(AdventureUtil.getAdventureFacet().miniToLegacy(
                I18n.tlLiteral("failedToParseConfig", file.toString(), backup.toString())));
        assertTrue(this.wasLogged(reported), "the console should carry the failedToParseConfig line, got " + this.loggedMessages());
    }

    @Test
    public void reloadReportsTheParseFailureInsteadOfSuccess() throws IOException {
        final File configFile = ess.getSettings().getConfigFile();
        write(configFile, BROKEN_CONFIG);

        // A player's permission checks answer false while Essence.TESTING is set, so the reload is run by the console.
        final ConsoleCommandSenderMock console = server.getConsoleSender();
        drainMessages(console);

        assertTrue(server.dispatchCommand(console, "ess reload"), "the reload command should run");

        final String said = messages(console);
        final String plainSaid = plain(said);
        final String success = plain(I18n.tlLiteral("essenceReload", ess.getDescription().getVersion()));
        assertFalse(plainSaid.contains(success), "a failed reload must not claim success: " + said);

        final File backup = ess.getSettings().getUnparseableConfigBackup();
        assertNotNull(backup, "the reload should still know where the unreadable file went");
        final String reported = plain(I18n.tlLiteral("failedToParseConfig", configFile.toString(), backup.toString()));
        assertTrue(plainSaid.contains(reported), "expected \"" + reported + "\" in \"" + said + "\"");
        assertFalse(ess.getSettings().getRespawnAtHome(), "the server should run on defaults after the failed reload");
    }

    private static void write(final File file, final String content) throws IOException {
        Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static void drainMessages(final MessageTarget target) {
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

    private boolean wasLogged(final String expected) {
        for (final LogRecord record : this.records) {
            if (record.getLevel().intValue() >= Level.SEVERE.intValue() && record.getMessage() != null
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
