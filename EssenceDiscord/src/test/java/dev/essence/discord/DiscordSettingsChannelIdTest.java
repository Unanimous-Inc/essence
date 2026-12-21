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
package dev.essence.discord;

import dev.essence.core.Essence;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what a {@code channels} entry does when it holds something that is not a channel id.
 *
 * <p>{@code DiscordSettings.reloadConfig} built its channel map from the entries of the {@code channels} section that
 * arrived as a {@code Long} and skipped every other one without a word, so a channel written as an id in quotes never
 * entered the map, and {@code getChannelId} answered {@code 0} for it: {@code getDefinedChannel} found no channel with
 * id {@code 0} and the message meant for it went to the primary one instead, with a line only when debug logging was
 * already on. The read now accepts digits — quoted or not, 17 to 19 of them — and reports every shape it refuses, so the
 * case pins the accepted one, each refused one by name, and the template's placeholder staying quiet.</p>
 */
public class DiscordSettingsChannelIdTest {

    @TempDir
    private File dataFolder;
    private EssenceDiscord plugin;
    private final List<LogRecord> logged = Collections.synchronizedList(new ArrayList<LogRecord>());
    private final Handler handler = new Handler() {
        @Override
        public void publish(final LogRecord record) {
            logged.add(record);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() throws SecurityException {
        }
    };

    @BeforeEach
    public void openSettings() {
        MockBukkit.mock();
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        final File userdata = new File(ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            assertTrue(userdata.mkdirs(), "the fixture userdata folder could not be created");
        }
        this.plugin = mock(EssenceDiscord.class);
        when(this.plugin.getDataFolder()).thenReturn(this.dataFolder);
        when(this.plugin.isInvalidStartup()).thenReturn(false);

        final Logger logger = Logger.getLogger("discord-settings-channel-id-test");
        logger.setUseParentHandlers(false);
        when(this.plugin.getLogger()).thenReturn(logger);
        this.handler.setLevel(Level.ALL);
        logger.addHandler(this.handler);
    }

    @AfterEach
    public void closeSettings() {
        Logger.getLogger("discord-settings-channel-id-test").removeHandler(this.handler);
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void theHarnessSeesTheModulesOwnWarning() {
        this.logged.clear();
        this.settingsWith("chat.discord-filter", "[");

        assertTrue(this.warnings().contains("chat.discord-filter"),
                "this harness cannot see the settings class's own warnings, so the case below would pass or fail"
                        + " without reading the log at all. The recorder saw: [" + this.warnings() + "]");
    }

    @Test
    public void aChannelWrittenAsDigitsIsReadAndEverythingElseIsReported() {
        this.logged.clear();
        assertEquals(875954211958992936L, this.settingsWith("channels.staff", "875954211958992936").getChannelId("staff"),
                "a channel id written in quotes is still dropped, so the staff messages it is meant to carry land on the"
                        + " primary channel");
        assertTrue(this.warnings().isEmpty(),
                "an id in quotes is now read, so it must not also be reported: [" + this.warnings() + "]");

        this.logged.clear();
        assertEquals(0L, this.settingsWith("channels.staff", "#general").getChannelId("staff"),
                "a channel mention is no longer read as 0, so this case does not describe the refusal it is about");
        final String mention = this.warnings();
        assertTrue(mention.contains("channels.staff"),
                "the warning does not name the key the operator has to fix: [" + mention + "]");
        assertTrue(mention.contains("#general"),
                "the warning does not quote the value that was refused: [" + mention + "]");
        assertTrue(mention.contains("primary"),
                "the warning does not say where those messages go instead: [" + mention + "]");

        this.logged.clear();
        assertEquals(0L, this.settingsWith("channels.staff", "general").getChannelId("staff"),
                "a channel name is no longer read as 0, so this case does not describe the refusal it is about");
        assertTrue(this.warnings().contains("channels.staff"),
                "a channel name is dropped without a word: [" + this.warnings() + "]");

        this.logged.clear();
        assertEquals(0L, this.settingsWith("channels.staff", "12345").getChannelId("staff"),
                "a digit string of the wrong length is read as a channel id, so the length bound is not holding");
        assertTrue(this.warnings().contains("12345"),
                "a digit string of the wrong length is refused without a word: [" + this.warnings() + "]");

        this.logged.clear();
        assertEquals(875954211958992936L, this.settingsWithId(875954211958992936L).getChannelId("staff"),
                "a real channel id no longer reads as itself, so every relayed message would land on the primary"
                        + " channel");
        assertTrue(this.warnings().isEmpty(),
                "a real channel id still logged a complaint: [" + this.warnings() + "]");

        this.logged.clear();
        assertEquals(0L, this.settingsWith("channels.staff", "000000000000000000").getChannelId("staff"),
                "the template's all-zero placeholder no longer reads as 0");
        assertTrue(this.warnings().isEmpty(),
                "the template's own placeholder logged a complaint on a fresh install: [" + this.warnings() + "]");
    }

    private DiscordSettings settingsWith(final String key, final String value) {
        final EssenceConfiguration writer = this.writer();
        writer.setProperty(key, value);
        return this.settingsFrom(writer);
    }

    private DiscordSettings settingsWithId(final long value) {
        final EssenceConfiguration writer = this.writer();
        writer.setProperty("channels.staff", value);
        return this.settingsFrom(writer);
    }

    private EssenceConfiguration writer() {
        final File file = new File(this.dataFolder, "config.yml");
        final EssenceConfiguration writer = new EssenceConfiguration(file, "/config.yml", EssenceDiscord.class);
        writer.load();
        return writer;
    }

    private DiscordSettings settingsFrom(final EssenceConfiguration writer) {
        assertTrue(writer.writeNow("the settings fixture"), "the fixture could not write the config");
        return new DiscordSettings(this.plugin);
    }

    private String warnings() {
        final StringBuilder said = new StringBuilder();
        synchronized (this.logged) {
            for (final LogRecord record : this.logged) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue() && record.getMessage() != null) {
                    said.append(record.getMessage()).append('\n');
                }
            }
        }
        return said.toString();
    }
}
