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
 * Pins what {@code xmpp.port} does when it holds something that is not a port.
 *
 * <p>{@code XMPPManager.connect} read the key with {@code config.getInt("xmpp.port", 5222)}, so a word the operator
 * pasted there — a service name, an address with the port still attached — became {@code 5222} without a word. The
 * connection then failed against a port nobody asked for, and the only line logged was the attempt itself
 * ("Connecting to xmpp server host:5222"), which reads as if the file had been understood. The case wants the key, the
 * value that was rejected and the port used instead, and a real port to stay quiet.</p>
 */
public class XmppPortKeyTest {

    private ServerMock server;
    private XMPPManager manager;
    private EssenceConfiguration config;
    private final List<LogRecord> captured = Collections.synchronizedList(new ArrayList<>());
    private Handler collector;

    @BeforeEach
    public void loadServerAndPlugins() throws Exception {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("xmppPortWorld");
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
                XmppPortKeyTest.this.captured.add(record);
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
        EssenceXMPP.getWrappedLogger().warning("xmpp.port harness probe");

        assertTrue(this.warningsAboutTheKey().contains("xmpp.port harness probe"),
                "this harness cannot see the addon's warnings, so the case below would pass or fail without reading the"
                        + " log at all. The recorder saw: [" + this.warningsAboutTheKey() + "]");
    }

    @Test
    public void aPortThatIsNotANumberIsReportedAndARealOneIsNot() throws Exception {
        final Method port = this.configuredPort();
        assertNotNull(port,
                "EssenceXMPP has no seam that reports the port the connection will use, so a 'xmpp.port' that is not a"
                        + " number is still replaced with 5222 without a word");

        this.captured.clear();
        this.config.setProperty("xmpp.port", "blabber.im:5223");
        assertEquals(5222, ((Integer) port.invoke(this.manager)).intValue(),
                "a port that is not a number no longer falls back to 5222, so this case does not describe the"
                        + " substitution it is about");

        final String said = this.warningsAboutTheKey();
        assertTrue(said.contains("xmpp.port"),
                "the warning does not name the key the operator has to fix: [" + said + "]");
        assertTrue(said.contains("blabber.im:5223"),
                "the warning does not quote the value that was rejected: [" + said + "]");
        assertTrue(said.contains("5222"),
                "the warning does not say which port the connection will use instead: [" + said + "]");

        this.captured.clear();
        this.config.setProperty("xmpp.port", 5223L);
        assertEquals(5223, ((Integer) port.invoke(this.manager)).intValue(),
                "a real port no longer decides where the connection goes, so the addon does not apply what the file"
                        + " says");
        assertTrue(this.warningsAboutTheKey().isEmpty(),
                "a real port still logged a complaint: [" + this.warningsAboutTheKey() + "]");

        this.captured.clear();
        this.config.removeProperty("xmpp.port");
        assertEquals(5222, ((Integer) port.invoke(this.manager)).intValue(),
                "the documented default port is no longer 5222 when the key is absent");
        assertTrue(this.warningsAboutTheKey().isEmpty(),
                "an absent port logged a complaint, so a server that never set the key would be warned for it: ["
                        + this.warningsAboutTheKey() + "]");
    }

    private String warningsAboutTheKey() {
        final StringBuilder said = new StringBuilder();
        synchronized (this.captured) {
            for (final LogRecord record : this.captured) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue()
                        && record.getMessage() != null && record.getMessage().contains("xmpp.port")) {
                    said.append(record.getMessage()).append('\n');
                }
            }
        }
        return said.toString();
    }

    /**
     * The method that reports the port the connection uses, or null when the relay has none.
     *
     * @return the seam this case drives
     */
    private Method configuredPort() {
        try {
            final Method seam = XMPPManager.class.getDeclaredMethod("configuredPort");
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
