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
package dev.essence.core.xmpp;

import dev.essence.core.Essence;
import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code log-level} does when it holds a word that is not a level name.
 *
 * <p>{@code XMPPManager} parsed the configured word with {@code Level.parse} and, on a failure, set the relay to
 * {@code INFO} without a word: an operator who wrote {@code warn} in {@code config.yml} read a file that looked
 * applied and received every INFO line the server produced. The case wants the key, the word that was rejected and the
 * level the relay is using, and the documented word to stay quiet while still being the level that takes effect.</p>
 */
public class XmppLogLevelKeyTest {

    private ServerMock server;
    private XMPPManager manager;
    private EssenceConfiguration config;
    private final List<LogRecord> captured = Collections.synchronizedList(new ArrayList<>());
    private Handler collector;

    @BeforeEach
    public void loadServerAndPlugins() throws Exception {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("xmppLevelWorld");
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        final File userdata = new File(ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            assertTrue(userdata.mkdirs(), "the fixture userdata folder could not be created");
        }
        MockBukkit.load(EssenceXMPP.class);
        this.manager = (XMPPManager) field(EssenceXMPP.class, "xmpp").get(EssenceXMPP.getInstance());
        assertNotNull(this.manager, "the addon did not build a manager, so nothing below could run");
        this.config = (EssenceConfiguration) field(XMPPManager.class, "config").get(this.manager);

        this.collector = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                XmppLogLevelKeyTest.this.captured.add(record);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };
        // The addon's logger is a LoggerProvider whose log(Level, String) forwards to the JUL logger it was built
        // over, so a handler on the provider alone would never see a record. Both are attached, and the guard case
        // below proves this harness can see an addon warning at all.
        EssenceXMPP.getWrappedLogger().addHandler(this.collector);
        Logger.getLogger("EssenceXMPP").addHandler(this.collector);
    }

    @AfterEach
    public void unloadServerAndPlugins() {
        if (this.collector != null) {
            EssenceXMPP.getWrappedLogger().removeHandler(this.collector);
            Logger.getLogger("EssenceXMPP").removeHandler(this.collector);
        }
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void theHarnessSeesAnAddonWarning() {
        this.captured.clear();
        EssenceXMPP.getWrappedLogger().warning("log-level harness probe");

        assertTrue(this.warningsAboutTheKey().contains("log-level harness probe"),
                "this harness cannot see the addon's warnings, so the case below would pass or fail without reading the"
                        + " log at all. The recorder saw: [" + this.warningsAboutTheKey() + "]");
    }

    @Test
    public void aWordThatIsNotALevelIsReportedAndTheDocumentedOneIsNot() throws Exception {
        final Method level = this.configuredLogLevel();
        assertNotNull(level,
                "EssenceXMPP has no seam that reports the level the relay settled on, so a 'log-level' typo is still"
                        + " replaced with INFO without a word");

        this.captured.clear();
        this.config.setProperty("log-level", "warn");
        assertEquals("warn", this.config.getString("log-level", "info"),
                "the fixture could not put 'warn' in log-level, so nothing below describes the substitution");
        assertEquals(Level.INFO, level.invoke(this.manager),
                "a word that is not a level name no longer falls back to INFO, so this case does not describe the"
                        + " substitution it is about");

        final String said = this.warningsAboutTheKey();
        assertTrue(said.contains("log-level"),
                "the warning does not name the key the operator has to fix: [" + said + "]");
        assertTrue(said.contains("warn"),
                "the warning does not quote the word that was rejected: [" + said + "]");
        assertTrue(said.contains("INFO"),
                "the warning does not say which level the relay is using instead: [" + said + "]");

        this.captured.clear();
        this.config.setProperty("log-level", "warning");
        assertEquals(Level.WARNING, level.invoke(this.manager),
                "the documented word no longer decides the level, so the relay does not apply what the file says");
        assertTrue(this.warningsAboutTheKey().isEmpty(),
                "a documented level still logged a complaint: [" + this.warningsAboutTheKey() + "]");
    }

    private String warningsAboutTheKey() {
        final StringBuilder said = new StringBuilder();
        synchronized (this.captured) {
            for (final LogRecord record : this.captured) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()
                        && record.getMessage() != null && record.getMessage().contains("log-level")) {
                    said.append(record.getMessage()).append('\n');
                }
            }
        }
        return said.toString();
    }

    /**
     * The method that reports the level the relay filters on, or null when the relay has none.
     *
     * @return the seam this case drives
     */
    private Method configuredLogLevel() {
        try {
            final Method seam = XMPPManager.class.getDeclaredMethod("configuredLogLevel");
            seam.setAccessible(true);
            return seam;
        } catch (final NoSuchMethodException absent) {
            return null;
        }
    }

    private static Field field(final Class<?> type, final String name) throws NoSuchFieldException {
        final Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
