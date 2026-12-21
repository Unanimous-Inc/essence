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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins that {@code /tpohere} asks the player it is about to move for the world they are being pulled into.
 *
 * <p>{@code Commandtpohere:25} reads {@code !user.isAuthorized("essence.worlds." + user.getWorld())} — the sender, in
 * the sender's own world — while the player it drags across is {@code player}. So a player with no right to the
 * sender's world is pulled in anyway, and a sender who happens to lack the node for the world they are standing in
 * blocks the command with a refusal that names a world they are already in. The two cases are those two halves.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so the nodes are
 * granted on real attachments and {@code Essence.TESTING} is cleared while the command runs. Teleports are refused at
 * {@code PreTeleportEvent}, the seam {@code CommandtpposTest} uses, because a move this mock server cannot carry
 * through throws out of the dispatch; the refusal this case is about happens before any move is attempted.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpohereWorldGateAsksTheMoverTest {

    private static final String DESTINATION_NODE = "essence.worlds.tpohereHere";

    private Essence ess;
    private ServerMock server;
    private World here;
    private World elsewhere;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.here = this.server.addSimpleWorld("tpohereHere");
        this.elsewhere = this.server.addSimpleWorld("tpohereElsewhere");

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);

        this.server.getPluginManager().registerEvents(new RefusingTeleports(), this.ess);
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
        Essence.TESTING = true;
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aPlayerWithoutTheDestinationNodeIsRefused() {
        final PlayerMock sender = this.online("tpohereSender", this.here, true);
        final PlayerMock stuck = this.online("tpohereStuck", this.elsewhere, false);

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.runTpohere(sender, stuck),
                "a player with no right to the sender's world was pulled into it, because the gate asked the sender "
                        + "about the world they were already standing in");
        assertEquals("noPerm", refused.getTlKey(),
                "the refusal was reported as something other than a missing permission: " + refused.getTlKey());
    }

    @Test
    public void aPlayerWithTheNodeTravelsEvenWhenTheSenderHasNone() {
        final PlayerMock sender = this.online("tpohereBareSender", this.here, false);
        final PlayerMock mover = this.online("tpohereAllowed", this.elsewhere, true);

        assertDoesNotThrow(() -> this.runTpohere(sender, mover),
                "the command refused a player who holds the destination node, because the sender lacks it for the "
                        + "world they are standing in");
    }

    private void runTpohere(final PlayerMock sender, final PlayerMock mover) throws Exception {
        final Commandtpohere command = new Commandtpohere();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, this.ess.getUser(sender), "tpohere", new String[]{mover.getName()});
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final World world, final boolean destinationNode) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
        if (destinationNode) {
            player.addAttachment(this.ess, DESTINATION_NODE, true);
        }
        this.created.add(player);
        return player;
    }

    /**
     * Refuses every teleport before it starts, so a move the mock server cannot finish never ends the run.
     */
    private static final class RefusingTeleports implements Listener {

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            event.setCancelled(true);
        }
    }
}
