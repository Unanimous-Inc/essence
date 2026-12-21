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
 * Pins what {@code console.log-level} does when it holds a word that is not a log level.
 *
 * <p>{@code DiscordSettings} read the key with {@code Level.toLevel(word, Level.INFO)}, which answers its default for
 * anything it does not recognise, so an operator who wrote {@code verbose} — or {@code warn}, whose level is spelled
 * {@code WARNING} — read a file that looked applied while the console relay carried every INFO line anyway. The case
 * wants the key, the word that was rejected and the level used instead, and a level name and a numeric level to stay
 * quiet while still being applied.</p>
 */
public class DiscordSettingsConsoleLevelTest {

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

        final Logger logger = Logger.getLogger("discord-settings-console-level-test");
        logger.setUseParentHandlers(false);
        when(this.plugin.getLogger()).thenReturn(logger);
        this.handler.setLevel(Level.ALL);
        logger.addHandler(this.handler);
    }

    @AfterEach
    public void closeSettings() {
        Logger.getLogger("discord-settings-console-level-test").removeHandler(this.handler);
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
    public void aWordThatIsNotALevelIsReportedAndTheDocumentedOnesAreNot() {
        this.logged.clear();
        assertEquals(Level.INFO, this.settingsWith("console.log-level", "verbose").getConsoleLogLevel(),
                "a word that is not a level name no longer falls back to INFO, so this case does not describe the"
                        + " substitution it is about");

        final String said = this.warnings();
        assertTrue(said.contains("console.log-level"),
                "the warning does not name the key the operator has to fix: [" + said + "]");
        assertTrue(said.contains("verbose"),
                "the warning does not quote the word that was rejected: [" + said + "]");
        assertTrue(said.contains("INFO"),
                "the warning does not say which level the relay is using instead: [" + said + "]");

        this.logged.clear();
        assertEquals(Level.FINE, this.settingsWith("console.log-level", "FINE").getConsoleLogLevel(),
                "a documented level name no longer decides the relay level, so the file does not decide what is sent");
        assertTrue(this.warnings().isEmpty(),
                "a documented level name still logged a complaint: [" + this.warnings() + "]");

        this.logged.clear();
        final Level numbered = this.settingsWith("console.log-level", "800").getConsoleLogLevel();
        assertEquals(800, numbered.intValue(),
                "a numeric level is refused now, so a setup that names its level by number would be told it is broken");
        assertTrue(this.warnings().isEmpty(),
                "a numeric level still logged a complaint: [" + this.warnings() + "]");
    }

    private DiscordSettings settingsWith(final String key, final String value) {
        final File file = new File(this.dataFolder, "config.yml");
        final EssenceConfiguration writer = new EssenceConfiguration(file, "/config.yml", EssenceDiscord.class);
        writer.load();
        writer.setProperty(key, value);
        assertTrue(writer.writeNow("the settings fixture"), "the fixture could not write " + key + " to the config");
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
