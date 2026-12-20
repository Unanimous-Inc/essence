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

import org.bukkit.command.PluginCommand;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.RegisteredListener;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a reload neither retains another {@link EssencePluginListener} in {@code confList}
 * nor leaves it unregistered: the plugin keeps one instance and re-registers that instance.
 *
 * <p>It also pins that {@code /essence reload} is reachable in any capitalisation, because every command label in
 * Bukkit is case-insensitive. The case lives here rather than beside the other {@code /essence} cases so a class
 * that reloads every store once does not do it inside a fixture the rest of its cases share.</p>
 */
public class ReloadListenerTest {

    private static final int RELOADS = 3;

    private ServerMock server;
    private Essence ess;

    @BeforeEach
    void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @SuppressWarnings("unchecked")
    private List<IConf> reloadListeners() {
        try {
            final Field field = Essence.class.getDeclaredField("confList");
            field.setAccessible(true);
            return (List<IConf>) field.get(this.ess);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer keeps its reload listeners in a confList field", ex);
        }
    }

    private List<EssencePluginListener> retainedPluginListeners() {
        final List<EssencePluginListener> retained = new ArrayList<>();
        for (final IConf iConf : this.reloadListeners()) {
            if (iConf instanceof EssencePluginListener) {
                retained.add((EssencePluginListener) iConf);
            }
        }
        return retained;
    }

    private List<RegisteredListener> pluginListenerRegistrations() {
        final List<RegisteredListener> registered = new ArrayList<>();
        for (final RegisteredListener listener : PluginEnableEvent.getHandlerList().getRegisteredListeners()) {
            if (listener.getPlugin() == this.ess && listener.getListener() instanceof EssencePluginListener) {
                registered.add(listener);
            }
        }
        return registered;
    }

    @Test
    public void repeatedReloadKeepsOneRegisteredPluginListener() {
        final int listenerCountAfterEnable = this.reloadListeners().size();
        final List<EssencePluginListener> afterEnable = this.retainedPluginListeners();

        assertEquals(1, afterEnable.size(), "Essence should keep exactly one plugin listener, not " + afterEnable.size());
        assertEquals(1, this.pluginListenerRegistrations().size(), "the plugin listener should be registered once with Bukkit");

        for (int reload = 0; reload < RELOADS; reload++) {
            this.ess.reload();
        }

        assertEquals(listenerCountAfterEnable, this.reloadListeners().size(),
                "confList grew from " + listenerCountAfterEnable + " to " + this.reloadListeners().size()
                        + " after " + RELOADS + " reloads");
        assertEquals(1, this.retainedPluginListeners().size(),
                "Essence kept " + this.retainedPluginListeners().size() + " plugin listeners after " + RELOADS + " reloads");
        assertSame(afterEnable.get(0), this.retainedPluginListeners().get(0),
                "reload replaced the plugin listener instead of reusing the retained instance");
        assertEquals(1, this.pluginListenerRegistrations().size(),
                "the plugin listener should still be registered exactly once after a reload");
    }

    @Test
    public void theReloadSubCommandIsReachedInAnotherCapitalisation() throws Exception {
        final PluginCommand command = this.server.getPluginCommand("essence");
        assertNotNull(command, "plugin.yml no longer declares /essence, so this case cannot dispatch it");
        final String version = this.ess.getDescription().getVersion();

        this.ess.onCommand(this.server.getConsoleSender(), command, "essence", new String[]{"RELOAD"});

        final String said = this.drainConsole();
        assertTrue(said.contains(this.rendered("essenceReload", version)),
                "/essence RELOAD answered with something other than a reload: the sub-command names are matched "
                        + "case-sensitively while every command label is not, so the branch that reloads was never "
                        + "reached. The console read: " + said);
        assertFalse(said.contains(this.rendered("internalError")),
                "/essence RELOAD arrived as an internal error: " + said);
    }

    /** The wording the console reads for a translation key, rendered the way the sender renders it. */
    private String rendered(final String key, final Object... args) {
        return this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args));
    }

    /** Everything the console has been told since the last drain. */
    private String drainConsole() {
        final MessageTarget console = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder said = new StringBuilder();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = console.nextMessage();
        }
        return said.toString();
    }
}
