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
package dev.essence.core;

import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /essence reload} says when {@code item-db-type} names a database the server cannot switch to
 * without a restart.
 *
 * <p>{@code Settings} re-reads the key on every reload, but the database is built once at enable — {@code Essence}
 * turns the value into a {@code FlatItemDb} or a {@code LegacyItemDb} in {@code getItemDbFromConfig} and keeps that
 * one instance for every later lookup — so a reload picks the value up and acts on none of it. The command still
 * answered "Essence reloaded", which is the one thing the operator takes away from the run and the opposite of what
 * {@code config.yml} says about the key. The reload now names the database in use and the one the file asks for, and
 * does not claim the change was applied.
 */
public class ItemDbTypeRestartTest {

    private ServerMock server;
    private Essence ess;
    private Settings settings;
    private ConsoleCommandSenderMock console;
    private File configFile;
    private String originalConfig;

    @BeforeEach
    public void setUp() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.settings = (Settings) this.ess.getSettings();
        this.console = this.server.getConsoleSender();
        this.configFile = this.settings.getConfigFile();
        assertTrue(this.configFile.exists(),
                "the file Settings reads 'item-db-type' from does not exist: " + this.configFile);
        this.originalConfig = new String(Files.readAllBytes(this.configFile.toPath()), StandardCharsets.UTF_8);
        this.drain();
    }

    @AfterEach
    public void tearDown() throws Exception {
        Files.write(this.configFile.toPath(), this.originalConfig.getBytes(StandardCharsets.UTF_8));
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * A changed value is named as needing a restart, and the reload does not say it applied one.
     */
    @Test
    public void aChangedItemDbTypeIsReportedAndNotClaimedAsApplied() throws Exception {
        final RecordingWarnings warnings = this.watch();
        try {
            this.writeKey("item-db-type", "csv");
            assertTrue(this.server.dispatchCommand(this.console, "essence reload"),
                    "the reload was refused before it ran, so this case cannot say what it told the operator");

            final String said = this.drain();
            final String reported = warnings.naming("item-db-type");
            assertFalse(reported.isEmpty(),
                    "an operator changed 'item-db-type' from auto to csv and ran /essence reload: every /give and "
                            + "/worth still resolves through the database built at enable, and the reload logged no "
                            + "line saying so. Every warning this reload logged: " + warnings.all());
            assertTrue(reported.contains("auto") && reported.contains("csv"),
                    "the line about 'item-db-type' does not quote the database in use and the one the file asks for, "
                            + "so the operator cannot tell what to switch from: " + reported);
            assertTrue(said.contains("item-db-type"),
                    "the reload did not tell the sender that 'item-db-type' needs a restart, so whoever ran the "
                            + "command sees a reload with nothing to act on: [" + said + "]");
            assertFalse(said.contains("reloaded"),
                    "the reload answered 'Essence reloaded' for a value it did not apply: the item database is still "
                            + "the one built at enable, so the claim is the opposite of what the key does. The sender "
                            + "was told: [" + said + "]");
        } finally {
            warnings.stop();
        }
    }

    /**
     * The same value the server is already running is quiet, and the reload still reports itself.
     */
    @Test
    public void anUnchangedItemDbTypeIsQuietAndTheReloadReportsItself() throws Exception {
        final RecordingWarnings warnings = this.watch();
        try {
            assertTrue(this.server.dispatchCommand(this.console, "essence reload"),
                    "the reload was refused before it ran, so this case cannot say what it told the operator");

            final String said = this.drain();
            assertTrue(warnings.naming("item-db-type").isEmpty(),
                    "'item-db-type' was reported on a reload that did not change it, so an operator cannot tell an "
                            + "edit from a no-op: " + warnings.all());
            assertTrue(said.contains("reloaded"),
                    "a reload with nothing to refuse did not say it reloaded, so this control is not reading the "
                            + "message the reported case is: [" + said + "]");
        } finally {
            warnings.stop();
        }
    }

    private void writeKey(final String key, final String value) throws Exception {
        this.settings.getConfig().setProperty(key, value);
        this.settings.getConfig().writeNow();
        this.settings.reloadConfig();
    }

    private String drain() {
        final StringBuilder said = new StringBuilder();
        String next = this.console.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = this.console.nextMessage();
        }
        return said.toString();
    }

    private RecordingWarnings watch() {
        final RecordingWarnings warnings = new RecordingWarnings();
        Logger.getLogger(this.ess.getName()).addHandler(warnings);
        return warnings;
    }

    /** Collects what one reload logs above INFO, so a case can quote the line instead of asserting its absence. */
    private final class RecordingWarnings extends Handler {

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
            Logger.getLogger(ItemDbTypeRestartTest.this.ess.getName()).removeHandler(this);
        }
    }
}
