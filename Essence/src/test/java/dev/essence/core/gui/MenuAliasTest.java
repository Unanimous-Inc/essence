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
package dev.essence.core.gui;

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.ChatColor;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins {@code /menu}: the alias for the {@code menu} node of {@code /essence}, so the same handler opens the same
 * screen, an argument after it is refused by the command's own usage rather than being read as a node, and a player
 * without the node is refused in the command's words.
 *
 * <p>Fixtures follow the other GUI suites: the world is added before the plugin enables, {@code Essence.TESTING} is
 * cleared after the load because it makes {@code User.isAuthorized} answer false for every node, and nodes are
 * granted by attachment rather than {@code op()} because an operator also holds every {@code default: op} node.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MenuAliasTest {

    /** What the menu node itself asks for. */
    private static final String NODE = "essence.gui.use";
    /** What the essence command asks for before any node is read, which /menu inherits as its alias. */
    private static final String COMMAND_NODE = "essence.essence";

    private ServerMock server;
    private Essence ess;
    private int serial;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("aliasWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        Essence.TESTING = false;
        this.stubMetrics();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A TESTING load skips the metrics wrapper, and every menu open counts through it. */
    private void stubMetrics() {
        final MetricsWrapper metrics = Mockito.mock(MetricsWrapper.class);
        Mockito.when(metrics.getRegistry()).thenReturn(new MetricsRegistry());
        try {
            final Field field = Essence.class.getDeclaredField("metrics");
            field.setAccessible(true);
            field.set(this.ess, metrics);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer holds its metrics wrapper in a metrics field", ex);
        }
    }

    @Test
    public void theAliasAndTheSubCommandOpenTheSameMenu() {
        final PlayerMock throughNode = this.allowedPlayer("ThroughNode");
        final PlayerMock throughAlias = this.allowedPlayer("ThroughAlias");

        assertTrue(this.server.dispatchCommand(throughNode, "essence menu"), "/essence menu runs");
        final MenuHolder fromNode = this.holder(throughNode);

        assertTrue(this.server.dispatchCommand(throughAlias, "menu"), "/menu runs");
        final MenuHolder fromAlias = this.holder(throughAlias);

        assertEquals(MenuHolder.Type.MAIN, fromNode.getType(), "/essence menu opens the top-level menu");
        assertEquals(fromNode.getType(), fromAlias.getType(), "/menu opens exactly what /essence menu opens");
    }

    @Test
    public void anArgumentAfterTheAliasAnswersWithTheCommandsUsage() {
        final PlayerMock player = this.player("AliasWithArgs");
        player.addAttachment(this.ess, COMMAND_NODE, true);
        // The command alone throws its way to the usage block, and that block is the wording the alias must give.
        this.server.dispatchCommand(player, "essence");
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/essence with no node answers with its usage");
        final List<String> expected = new ArrayList<>();
        for (final String line : commandSays) {
            expected.add(line.replace("/essence", "/menu"));
        }

        // A node name is the argument that would be obeyed if the alias forwarded its arguments.
        this.server.dispatchCommand(player, "menu reload");

        assertEquals(expected, this.drain(player), "/menu takes no arguments, so it answers with the same usage");
        assertFalse(this.isMenuOpen(player), "and the refused invocation opened nothing");
    }

    @Test
    public void aPlayerWithoutTheNodeIsRefusedInTheCommandsWords() {
        final PlayerMock player = this.player("AliasRefused");
        player.addAttachment(this.ess, COMMAND_NODE, true);
        player.addAttachment(this.ess, NODE, false);

        this.server.dispatchCommand(player, "essence menu");
        final List<String> commandSays = this.drain(player);
        assertFalse(commandSays.isEmpty(), "/essence menu refuses a player without the node");

        this.server.dispatchCommand(player, "menu");

        assertEquals(commandSays, this.drain(player), "the alias refuses in the command's own words");
        assertFalse(this.isMenuOpen(player), "a refused alias opens nothing");
    }

    /**
     * A screen name the node does not know opened the top-level menu, so a typo read as the screen the player
     * meant being there: nothing said what had gone wrong, and the menu they were shown was not the one they
     * asked for.
     */
    @Test
    public void anUnknownScreenNameIsNamedInsteadOfOpeningTheTopMenu() {
        final PlayerMock player = this.allowedPlayer("ScreenTypo");

        this.server.dispatchCommand(player, "essence menu homse");

        final List<String> said = this.drain(player);
        assertFalse(said.isEmpty(), "/essence menu homse answers the player something");
        final String all = String.join(" ", said);
        assertTrue(all.contains("homse"), "the answer names the screen that does not exist: " + all);
        assertFalse(this.isMenuOpen(player), "an unknown screen name opens nothing");
    }

    /**
     * The node reads one screen name. A second argument was not read at all: the screen the first one names
     * opened and the word after it vanished, so a person who typed something more saw a menu and no hint that
     * the rest of the line had been ignored.
     */
    @Test
    public void aSecondArgumentIsNamedInsteadOfBeingIgnored() {
        final PlayerMock player = this.allowedPlayer("ScreenExtra");

        this.server.dispatchCommand(player, "essence menu homes now");

        final List<String> said = this.drain(player);
        assertEquals(1, said.size(), "/essence menu homes now answers the player once: " + said);
        assertEquals(this.bundleLine("menuOnlyOneScreenName", "now", "essence", "homes"),
                ChatColor.stripColor(said.get(0)),
                "the refusal is the bundle's own sentence, naming the argument that was not read");
        assertFalse(this.isMenuOpen(player), "a refused invocation opens nothing");
    }

    /** The sentence the bundle renders for a key, with its colour codes removed. */
    private String bundleLine(final String key, final Object... args) {
        return ChatColor.stripColor(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    /**
     * A player who may run the command and reach the {@code menu} node: {@code essence.essence} is what
     * {@code /essence} asks for before any node is read, and an alias inherits it.
     */
    private PlayerMock allowedPlayer(final String name) {
        final PlayerMock player = this.player(name);
        player.addAttachment(this.ess, COMMAND_NODE, true);
        player.addAttachment(this.ess, NODE, true);
        return player;
    }

    /** Reads everything a player was sent since the last drain, in order. */
    private List<String> drain(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String message = player.nextMessage();
        while (message != null) {
            messages.add(message);
            message = player.nextMessage();
        }
        return messages;
    }

    /**
     * MockBukkit hands out a fresh view on every call, so the top inventory is read once: asking twice can answer a
     * live one and then a null.
     */
    private boolean isMenuOpen(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        if (view == null) {
            return false;
        }
        final Inventory top = view.getTopInventory();
        return top != null && top.getHolder() instanceof MenuHolder;
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertNotNull(view, "expected an open inventory for " + player.getName());
        final Inventory top = view.getTopInventory();
        assertNotNull(top, "expected a top inventory for " + player.getName());
        assertTrue(top.getHolder() instanceof MenuHolder, "expected an Essence menu for " + player.getName());
        return (MenuHolder) top.getHolder();
    }

    private PlayerMock player(final String name) {
        this.serial++;
        return this.server.addPlayer(name + this.serial);
    }
}
