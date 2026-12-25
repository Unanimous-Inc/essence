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
import org.bukkit.BanList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /unbanip <ip>} guarded only {@code args.length < 1}, so {@code /unbanip 10.0.0.1 extra} pardoned the address
 * and dropped the trailing word in silence — a moderation action ran on a line the sender did not have read whole.
 *
 * <p>The command takes one address, so a second word is its own usage refusal and the ban stays in place.</p>
 */
public class UnbanipTrailingArgumentTest {

    private static final String ADDRESS = "10.0.0.1";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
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
    public void aTrailingWordIsRefusedRatherThanPardoningWithItDropped() throws Exception {
        server.getBanList(BanList.Type.IP).addBan(ADDRESS, "fixture ban",
                new Date(System.currentTimeMillis() + 3_600_000L), null);
        assertTrue(server.getBanList(BanList.Type.IP).isBanned(ADDRESS),
                "the fixture could not ban " + ADDRESS + ", so this case would prove nothing");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());

        final Commandunbanip command = new Commandunbanip();
        command.setEssence(ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, console, "unbanip", new String[] {ADDRESS, "extra"}),
                "/unbanip " + ADDRESS + " extra was accepted: the trailing word was dropped and the address was "
                        + "pardoned, so the moderator believes the whole line they typed was read");
        assertTrue(server.getBanList(BanList.Type.IP).isBanned(ADDRESS),
                "the refused /unbanip still pardoned " + ADDRESS + ", which lifts a ban nobody asked to lift");
    }
}
