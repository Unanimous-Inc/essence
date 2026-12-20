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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the two decisions the dispatcher makes before any command body runs: which command object a
 * typed label resolves to, and whether the sender is allowed to reach it.
 *
 * <p>A case that has to prove a command actually ran is driven from the console, because
 * {@code Essence.TESTING} makes {@link User#isAuthorized(String)} answer false for every node, so a
 * player dispatch can only ever demonstrate the denial.</p>
 */
public class CommandDispatchTest {

    private ServerMock server;
    private Essence ess;
    private ConsoleCommandSenderMock console;
    private PlayerMock player;
    private PlayerMock bystander;

    @BeforeEach
    void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("dispatchWorld");
        this.console = this.server.getConsoleSender();
        this.player = this.server.addPlayer("testPlayer");
        this.bystander = this.server.addPlayer("bystander");
        this.ess.getUser(this.player);
        this.ess.getUser(this.bystander);
        drain(this.console);
        drain(this.player);
        drain(this.bystander);
    }

    @AfterEach
    void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    @Test
    public void anAliasReachesTheSameCommandAsThePrimaryName() {
        assertTrue(this.server.dispatchCommand(this.console, "broadcast hello all"), "the primary name should be dispatched");
        final String byName = drain(this.player);

        assertTrue(this.server.dispatchCommand(this.console, "bc hello all"), "the alias should be dispatched");
        final String byAlias = drain(this.player);

        assertFalse(byName.isEmpty(), "the primary name has to reach /broadcast to have something to compare against");
        assertEquals(byName, byAlias, "the same command must answer under its alias");
    }

    @Test
    public void aConsoleSourceIsAuthorizedWithoutANode() {
        assertTrue(new CommandSource(this.ess, this.console).isAuthorized("essence.broadcast"),
                "console holds every node by definition, so the dispatcher must not refuse it");
        assertFalse(new CommandSource(this.ess, this.player).isAuthorized("essence.broadcast"),
                "a player without the node is not authorized");
    }

    @Test
    public void anUnauthorizedSenderNeverReachesTheCommand() {
        assertTrue(this.server.dispatchCommand(this.player, "bc leaked"), "the denial is handled, not thrown out of dispatch");

        final String refusal = this.player.nextMessage();
        assertNotNull(refusal, "a refused sender is told why");
        assertTrue(refusal.contains("essence.broadcast"), "the refusal names the node that was missing, got [" + refusal + "]");
        assertNull(this.bystander.nextMessage(), "a refused sender must not have broadcast anything");
    }

    private static String drain(final MessageTarget target) {
        final StringBuilder said = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = target.nextMessage();
        }
        return said.toString();
    }
}
