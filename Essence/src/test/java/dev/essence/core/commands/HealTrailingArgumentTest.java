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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /heal <player>} guarded only {@code args.length < 1}, so {@code /heal Steve extra} healed Steve and dropped
 * the trailing word in silence — the sender believes the whole line was read.
 *
 * <p>The command takes a player and nothing else, in the player form and the console form alike, so any other count is
 * its own usage refusal and nobody is healed.</p>
 */
public class HealTrailingArgumentTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("healTrailingWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayerTrailingWordIsRefusedRatherThanHealingWithItDropped() throws Exception {
        final PlayerMock sender = server.addPlayer("healTrailingSender");
        final PlayerMock target = server.addPlayer("healTrailingTarget");
        target.setHealth(10.0);
        sender.addAttachment(ess, "essence.heal.others", true);
        final User user = ess.getUser(sender);

        final Commandheal command = new Commandheal();
        command.setEssence(ess);

        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(server, user, "heal", new String[] {target.getName(), "extra"}),
                    "/heal " + target.getName() + " extra was accepted: the trailing word was dropped and the target "
                            + "was healed, so the sender believes the whole line they typed was read");
        } finally {
            Essence.TESTING = true;
        }
        assertEquals(10.0, target.getHealth(), 0.0,
                "/heal " + target.getName() + " extra healed the target anyway: the target reads "
                        + target.getHealth() + " health rather than 10");
    }

    @Test
    public void aConsoleTrailingWordIsRefusedRatherThanHealingWithItDropped() throws Exception {
        final PlayerMock target = server.addPlayer("healConsoleTarget");
        target.setHealth(10.0);

        final Commandheal command = new Commandheal();
        command.setEssence(ess);
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, console, "heal", new String[] {target.getName(), "extra"}),
                "/heal " + target.getName() + " extra from the console was accepted: the trailing word was dropped "
                        + "and the target was healed rather than the line refused");
        assertEquals(10.0, target.getHealth(), 0.0,
                "/heal " + target.getName() + " extra from the console healed the target anyway: the target reads "
                        + target.getHealth() + " health rather than 10");
    }
}
