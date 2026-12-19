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
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Covers {@code /near}'s unknown-name argument: an argument that is not a radius is read as a player name, and a name
 * that resolves to nobody used to be swallowed, so the sender was answered with their own neighbours and no word about
 * the name they typed.
 *
 * <p>The radius form is untouched: {@code /near 200} still lists the sender's neighbours, which is why the refusal here
 * only covers the argument that was meant to be a name.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CommandNearTest {

    private ServerMock server;
    private Essence ess;
    private World world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("nearTestWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void anUnknownNameIsRefusedInsteadOfListingTheSenderNeighbours() {
        final PlayerMock sender = this.server.addPlayer("nearSender");
        sender.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        final User user = this.ess.getUser(sender);
        final PlayerMock neighbour = this.server.addPlayer("nearNeighbour");
        neighbour.teleport(new Location(this.world, 5.5, 64.0, 0.5));
        this.ess.getUser(neighbour);
        this.drain(sender);

        final Commandnear command = new Commandnear();
        command.setEssence(this.ess);

        assertThrows(PlayerNotFoundException.class,
                () -> command.run(this.server, user, "near", new String[]{"Nosuch"}),
                "/near Nosuch answered as if the name had not been typed, so the sender could not tell that their "
                        + "argument had been ignored");
        assertNull(sender.nextMessage(),
                "the refused /near still sent the sender a neighbour list, which answers a question they did not ask");
    }

    private void drain(final PlayerMock player) {
        String message = player.nextMessage();
        while (message != null) {
            message = player.nextMessage();
        }
    }
}
