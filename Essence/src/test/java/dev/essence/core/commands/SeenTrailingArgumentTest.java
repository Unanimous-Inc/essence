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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /seen <player>} guarded only {@code args.length < 1}, so {@code /seen Steve extra} printed the whole seen
 * report for the first word and dropped the trailing word in silence — the sender believes the line was read whole.
 *
 * <p>The command takes one player name, so a second word is its own usage refusal and no seen report is sent.</p>
 */
public class SeenTrailingArgumentTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("seenTrailingWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aTrailingWordIsRefusedRatherThanReportingWithItDropped() throws Exception {
        final PlayerMock target = server.addPlayer("seenTrailingTarget");
        ess.getUser(target);
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());

        final Commandseen command = new Commandseen();
        command.setEssence(ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, console, "seen", new String[] {target.getName(), "extra"}),
                "/seen " + target.getName() + " extra was accepted: the trailing word was dropped and the seen "
                        + "report for the first word was printed, so the sender believes the whole line was read");
    }
}
