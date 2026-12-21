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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence homes} completes only the sub-commands its sender can actually run.
 *
 * <p>Both words the node completes are gated in {@code run}: {@code fix} on {@code essence.essence.homes.fix} and
 * {@code delete} on {@code essence.essence.homes.delete}. A completion that offers them regardless teaches a sender
 * holding only {@code essence.essence} to type a sub-command that answers {@code noPerm}, which is the text form of a
 * menu row that cannot work.</p>
 */
public class HomesTabCompletionTest {

    private ServerMock server;
    private Essence ess;
    private HomesCommand homes;

    @BeforeEach
    public void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.homes = new HomesCommand();
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aSenderHoldingNeitherNodeIsOfferedNeitherSubCommand() {
        final PlayerMock player = this.server.addPlayer("nobody");
        final List<String> offered = this.homes.tabComplete(new CommandSource(this.ess, player), "homes",
                new String[]{""});

        assertFalse(offered.contains("delete"),
                "a sender without essence.essence.homes.delete is offered 'delete', and /essence homes delete answers "
                        + "noPerm for exactly that sender: the completion taught a sub-command the run refuses. "
                        + "Offered: " + offered);
        assertFalse(offered.contains("fix"),
                "a sender without essence.essence.homes.fix is offered 'fix', and /essence homes fix answers noPerm for "
                        + "exactly that sender. Offered: " + offered);
    }

    @Test
    public void aSenderHoldingOnlyDeleteIsOfferedDeleteAndNotFix() {
        final PlayerMock player = this.server.addPlayer("deleter");
        player.addAttachment(this.ess, "essence.essence.homes.delete", true);
        // User.isAuthorized answers false for every node while Essence.TESTING is set, whatever the player holds, so
        // the allowed direction can only be shown with it cleared.
        Essence.TESTING = false;
        try {
            final List<String> offered = this.homes.tabComplete(new CommandSource(this.ess, player), "homes",
                    new String[]{""});

            assertTrue(offered.contains("delete"),
                    "a sender holding essence.essence.homes.delete is not offered 'delete', so the completion hides a "
                            + "sub-command the run would accept. Offered: " + offered);
            assertFalse(offered.contains("fix"),
                    "a sender holding only essence.essence.homes.delete is offered 'fix', whose run answers noPerm for "
                            + "that sender. Offered: " + offered);
        } finally {
            Essence.TESTING = true;
        }
    }
}
