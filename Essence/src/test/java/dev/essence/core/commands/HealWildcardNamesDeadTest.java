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
package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.command.PluginCommand;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /heal *} names the target it could not heal and heals the rest.
 *
 * <p>A dead target is refused with {@code healDead}, which says "You cannot heal someone who is dead!" and carries no
 * name, so a staffer running the command over a selector read a sentence that could not say which of the selected
 * players it was about. The loop answers a per-target exemption and carries on, so this case asserts both halves: the
 * dead target is named, and a living target selected alongside them is still healed.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HealWildcardNamesDeadTest {

    private static final String DEAD = "healWildcardDead";
    private static final String LIVING = "healWildcardLiving";

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("healWildcardWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void resetState() {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void theDeadTargetIsNamedAndTheLivingOneIsHealed() throws Exception {
        final PlayerMock dead = this.online(DEAD);
        final PlayerMock living = this.online(LIVING);
        dead.setHealth(0.0D);
        living.setHealth(10.0D);
        assertEquals(0.0D, dead.getHealth(), 0.001D, "the fixture could not make its target dead");

        final ConsoleCommandSenderMock console = this.server.getConsoleSender();
        this.dispatch(console, "heal", "*");

        final String said = this.messages(console);
        assertTrue(said.contains(DEAD),
                "the sender was never told which selected player could not be healed: [" + said + "]");
        assertEquals(living.getMaxHealth(), living.getHealth(), 0.001D,
                "the run stopped at the dead target, so the living one selected with them was never healed: ["
                        + said + "]");
        assertEquals(0.0D, dead.getHealth(), 0.001D, "the run healed a player it had been told was dead");
    }

    private PlayerMock online(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        assertNotNull(this.ess.getUser(player), "the fixture could not create a user for " + name);
        return player;
    }

    private void dispatch(final ConsoleCommandSenderMock console, final String commandName, final String... args)
            throws Exception {
        final PluginCommand command = this.server.getPluginCommand(commandName);
        assertNotNull(command, "plugin.yml no longer declares /" + commandName);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.ess.onCommand(console, command, commandName, args);
        } finally {
            Essence.TESTING = testing;
        }
    }

    private String messages(final ConsoleCommandSenderMock console) {
        final StringBuilder said = new StringBuilder();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = console.nextMessage();
        }
        return said.toString();
    }
}
