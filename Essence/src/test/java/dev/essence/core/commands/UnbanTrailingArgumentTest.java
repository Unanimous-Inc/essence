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
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /unban <player>} guarded only {@code args.length < 1}, so {@code /unban Steve extra} pardoned the name and
 * dropped the trailing word in silence — a moderation action ran on a line the moderator did not have read whole.
 *
 * <p>The command takes one name, so a second word is its own usage refusal and the ban stays in place.</p>
 */
public class UnbanTrailingArgumentTest {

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
        final PlayerMock target = server.addPlayer("unbanTrailingTarget");
        final String name = target.getName();
        target.disconnect();
        TestTeardown.settleAsyncWork(server);
        server.getBanList(BanList.Type.NAME).addBan(name, "fixture ban",
                new Date(System.currentTimeMillis() + 3_600_000L), null);
        assertTrue(server.getBanList(BanList.Type.NAME).isBanned(name),
                "the fixture could not ban " + name + ", so this case would prove nothing");
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());

        final Commandunban command = new Commandunban();
        command.setEssence(ess);

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, console, "unban", new String[] {name, "extra"}),
                "/unban " + name + " extra was accepted: the trailing word was dropped and the name was pardoned, so "
                        + "the moderator believes the whole line they typed was read");
        assertTrue(server.getBanList(BanList.Type.NAME).isBanned(name),
                "the refused /unban still pardoned " + name + ", which lifts a ban nobody asked to lift");
    }
}
