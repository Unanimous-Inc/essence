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
 * Pins what {@code guild} does when it holds something that is not a server id.
 *
 * <p>{@code DiscordSettings.getGuildId} read the key with {@code config.getLong("guild", 0)}, so a word the operator
 * pasted there — the server's name, an invite code, a channel id — became {@code 0} without a word. The connection then
 * refuses with {@code discordErrorNoGuild} ("Invalid or missing server ID!"), which tells the operator the id is
 * missing rather than unreadable, and never names the key. The case wants the key, the value that was rejected and the
 * substitution, and the numeric id the shipped template ships — and a real id — to stay quiet.</p>
 */
public class DiscordSettingsGuildIdTest {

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

        final Logger logger = Logger.getLogger("discord-settings-guild-id-test");
        logger.setUseParentHandlers(false);
        when(this.plugin.getLogger()).thenReturn(logger);
        this.handler.setLevel(Level.ALL);
        logger.addHandler(this.handler);
    }

    @AfterEach
    public void closeSettings() {
        Logger.getLogger("discord-settings-guild-id-test").removeHandler(this.handler);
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
    public void aGuildThatIsNotAnIdIsReportedAndANumericOneIsNot() {
        this.logged.clear();
        assertEquals(0L, this.settingsWith("guild", "my-server-name").getGuildId(),
                "a guild that is not a number no longer reads as 0, so this case does not describe the substitution"
                        + " it is about");

        final String said = this.warnings();
        assertTrue(said.contains("guild"),
                "the warning does not name the key the operator has to fix: [" + said + "]");
        assertTrue(said.contains("my-server-name"),
                "the warning does not quote the value that was rejected: [" + said + "]");
        assertTrue(said.contains("0"),
                "the warning does not say what the read answered instead: [" + said + "]");

        this.logged.clear();
        assertEquals(875954211958992936L, this.settingsWith("guild", "875954211958992936").getGuildId(),
                "a numeric guild id no longer reads as itself, so a working setup would stop connecting");
        assertTrue(this.warnings().isEmpty(),
                "a numeric guild id still logged a complaint: [" + this.warnings() + "]");

        this.logged.clear();
        final DiscordSettings shipped = this.settingsWith("guild", "000000000000000000");
        assertEquals(0L, shipped.getGuildId(),
                "the template's all-zero placeholder no longer reads as 0, so the shipped file would change meaning");
        assertTrue(this.warnings().isEmpty(),
                "the template's own placeholder logged a complaint: [" + this.warnings() + "]");
    }

    @Test
    public void aGuildIdOfTheWrongLengthIsRefusedWhereAChannelIdIs() {
        this.logged.clear();
        assertEquals(0L, this.settingsWith("guild", "12345").getGuildId(),
                "a five-digit guild is read as a server id, so this key does not hold the same bound the channels read"
                        + " holds");

        final String said = this.warnings();
        assertTrue(said.contains("guild"),
                "the warning does not name the key the operator has to fix: [" + said + "]");
        assertTrue(said.contains("12345"),
                "the warning does not quote the value that was refused: [" + said + "]");
        assertTrue(said.contains("primary") || said.contains("17 to 19"),
                "the warning does not say what a server id is: [" + said + "]");

        this.logged.clear();
        assertEquals(12345678901234567L, this.settingsWith("guild", "12345678901234567").getGuildId(),
                "a quoted server id of a real length no longer reads as itself, so a working setup would stop"
                        + " connecting");
        assertTrue(this.warnings().isEmpty(),
                "a server id of a real length still logged a complaint: [" + this.warnings() + "]");
    }

    @Test
    public void aGuildWrittenAsANumberIsHeldToTheSameBoundAsText() {
        this.logged.clear();
        assertEquals(0L, this.settingsWithNumber("guild", 12345L).getGuildId(),
                "an unquoted five-digit guild is read as a server id, so the bound covers text and not the numbers a"
                        + " YAML file really holds");

        final String said = this.warnings();
        assertTrue(said.contains("guild"),
                "the warning does not name the key the operator has to fix: [" + said + "]");
        assertTrue(said.contains("12345"),
                "the warning does not quote the value that was refused: [" + said + "]");

        this.logged.clear();
        assertEquals(875954211958992936L, this.settingsWithNumber("guild", 875954211958992936L).getGuildId(),
                "a real server id written as a number no longer reads as itself, so a working setup would stop"
                        + " connecting");
        assertTrue(this.warnings().isEmpty(),
                "a real server id written as a number still logged a complaint: [" + this.warnings() + "]");
    }

    private DiscordSettings settingsWithNumber(final String key, final long value) {
        final File file = new File(this.dataFolder, "config.yml");
        final EssenceConfiguration writer = new EssenceConfiguration(file, "/config.yml", EssenceDiscord.class);
        writer.load();
        writer.setProperty(key, value);
        assertTrue(writer.writeNow("the settings fixture"), "the fixture could not write " + key + " to the config");
        return new DiscordSettings(this.plugin);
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
