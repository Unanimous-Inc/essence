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
 * {@code /feed <player>} guarded only {@code args.length < 1} on the console form and {@code args.length > 0} on the
 * player form, so {@code /feed Steve extra} fed Steve and dropped the trailing word in silence — the sender believes
 * the whole line was read.
 *
 * <p>The command takes a player and nothing else, in both forms alike, so any other count is its own usage refusal and
 * nobody is fed.</p>
 */
public class FeedTrailingArgumentTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("feedTrailingWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayerTrailingWordIsRefusedRatherThanFeedingWithItDropped() throws Exception {
        final PlayerMock sender = server.addPlayer("feedTrailingSender");
        final PlayerMock target = server.addPlayer("feedTrailingTarget");
        target.setFoodLevel(10);
        sender.addAttachment(ess, "essence.feed.others", true);
        final User user = ess.getUser(sender);

        final Commandfeed command = new Commandfeed();
        command.setEssence(ess);

        Essence.TESTING = false;
        try {
            assertThrows(NotEnoughArgumentsException.class,
                    () -> command.run(server, user, "feed", new String[] {target.getName(), "extra"}),
                    "/feed " + target.getName() + " extra was accepted: the trailing word was dropped and the target "
                            + "was fed, so the sender believes the whole line they typed was read");
        } finally {
            Essence.TESTING = true;
        }
        assertEquals(10, target.getFoodLevel(),
                "/feed " + target.getName() + " extra fed the target anyway: the target reads "
                        + target.getFoodLevel() + " food level rather than 10");
    }

    @Test
    public void aConsoleTrailingWordIsRefusedRatherThanFeedingWithItDropped() throws Exception {
        final PlayerMock target = server.addPlayer("feedConsoleTarget");
        target.setFoodLevel(10);

        final Commandfeed command = new Commandfeed();
        command.setEssence(ess);
        final CommandSource console = new CommandSource(ess, server.getConsoleSender());

        assertThrows(NotEnoughArgumentsException.class,
                () -> command.run(server, console, "feed", new String[] {target.getName(), "extra"}),
                "/feed " + target.getName() + " extra from the console was accepted: the trailing word was dropped "
                        + "and the target was fed rather than the line refused");
        assertEquals(10, target.getFoodLevel(),
                "/feed " + target.getName() + " extra from the console fed the target anyway: the target reads "
                        + target.getFoodLevel() + " food level rather than 10");
    }
}
