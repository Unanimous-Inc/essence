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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what the console relay says when a line cannot be delivered to one of the users it mirrors the server log to.
 *
 * <p>{@code XMPPManager}'s relay loop collected the users whose {@code sendMessage} answered false into
 * {@code failedUsers} and then removed them from {@code logUsers} for the rest of the session. The loop's other failure
 * branch logs "Failed to deliver log message! Disabling logging to XMPP." — this one said nothing at all, so an
 * operator's log mirror stopped after one failed line and only a reload brought it back, with nothing in the console to
 * say it had happened. The case wants the drop named: which address stopped, and that the relay is no longer sending to
 * it.</p>
 */
public class XmppRelayDropReportTest {

    private ServerMock server;
    private XMPPManager manager;
    private final List<LogRecord> captured = Collections.synchronizedList(new ArrayList<>());
    private Handler collector;

    @BeforeEach
    public void loadServerAndPlugins() throws Exception {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("xmppRelayDropWorld");
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        final File userdata = new File(ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            assertTrue(userdata.mkdirs(), "the fixture userdata folder could not be created");
        }
        MockBukkit.load(EssenceXMPP.class);
        this.manager = (XMPPManager) field(EssenceXMPP.class, "xmpp").get(EssenceXMPP.getInstance());
        assertNotNull(this.manager, "the addon did not build a manager, so nothing below could run");

        this.collector = new Handler() {
            @Override
            public void publish(final LogRecord record) {
                XmppRelayDropReportTest.this.captured.add(record);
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
        EssenceXMPP.getWrappedLogger().warning("relay drop harness probe");

        assertTrue(this.warnings().contains("relay drop harness probe"),
                "this harness cannot see the addon's warnings, so the case below would pass or fail without reading the"
                        + " log at all. The recorder saw: [" + this.warnings() + "]");
    }

    @Test
    public void aLogUserThatCouldNotBeReachedIsNamed() throws Exception {
        final Method drop = this.dropUndeliveredLogUsers();
        assertNotNull(drop,
                "EssenceXMPP drops a log user whose line could not be delivered without a word, so an operator's log"
                        + " mirror stops after one failed line and the console says nothing");

        this.setLogUsers(new ArrayList<>(Arrays.asList("spy@example.com", "other@example.com")));
        this.captured.clear();
        drop.invoke(this.manager, Collections.singleton("spy@example.com"));

        final String said = this.warnings();
        assertTrue(said.contains("spy@example.com"),
                "the warning does not name the address that stopped receiving the log: [" + said + "]");
        assertTrue(said.contains("log"),
                "the warning does not say what stopped: [" + said + "]");
        assertEquals(Collections.singletonList("other@example.com"), this.logUsers(),
                "the relay still sends to the user it could not reach, so the case does not describe a drop at all");

        this.captured.clear();
        drop.invoke(this.manager, new HashSet<String>());
        assertTrue(this.warnings().isEmpty(),
                "a pass where every line was delivered logged a complaint: [" + this.warnings() + "]");
        assertEquals(Collections.singletonList("other@example.com"), this.logUsers(),
                "a pass with no failed user changed who the relay sends to");
    }

    @SuppressWarnings("unchecked")
    private List<String> logUsers() throws Exception {
        return (List<String>) field(XMPPManager.class, "logUsers").get(this.manager);
    }

    private void setLogUsers(final List<String> users) throws Exception {
        field(XMPPManager.class, "logUsers").set(this.manager, users);
    }

    private String warnings() {
        final StringBuilder said = new StringBuilder();
        synchronized (this.captured) {
            for (final LogRecord record : this.captured) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue() && record.getMessage() != null) {
                    said.append(record.getMessage()).append('\n');
                }
            }
        }
        return said.toString();
    }

    /**
     * The method the relay loop calls to drop the users whose line could not be delivered, or null when the loop drops
     * them itself.
     *
     * @return the seam this case drives
     */
    private Method dropUndeliveredLogUsers() {
        for (final Method candidate : XMPPManager.class.getDeclaredMethods()) {
            if (candidate.getName().equals("dropUndeliveredLogUsers")) {
                candidate.setAccessible(true);
                return candidate;
            }
        }
        return null;
    }

    private static Field field(final Class<?> type, final String name) throws NoSuchFieldException {
        final Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
