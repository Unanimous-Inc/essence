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
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * {@code /whois <player>} guarded only {@code args.length < 1}, so {@code /whois Steve extra} printed the whole whois
 * report for the first word and dropped the trailing word in silence — the sender believes the line was read whole.
 *
 * <p>The command takes one player name, so a second word is its own usage refusal and no whois line is sent.</p>
 */
public class WhoisTrailingArgumentTest {

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("whoisTrailingWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aTrailingWordIsRefusedRatherThanReportingWithItDropped() throws Exception {
        final PlayerMock sender = server.addPlayer("whoisTrailingSender");
        final PlayerMock target = server.addPlayer("whoisTrailingTarget");
        sender.teleport(new Location(world, 0.5, 64.0, 0.5));
        target.teleport(new Location(world, 5.5, 64.0, 0.5));
        ess.getUser(sender);
        ess.getUser(target);
        drain(sender);
        final CommandSource source = new CommandSource(ess, sender);

        final Commandwhois command = new Commandwhois();
        command.setEssence(ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, source, "whois", new String[] {target.getName(), "extra"}),
                "/whois " + target.getName() + " extra was accepted: the trailing word was dropped and the whois "
                        + "report for the first word was printed, so the sender believes the whole line was read");
        assertNull(sender.nextMessage(),
                "the refused /whois still sent the sender a whois line, which answers a question they did not ask");
    }

    private static void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
