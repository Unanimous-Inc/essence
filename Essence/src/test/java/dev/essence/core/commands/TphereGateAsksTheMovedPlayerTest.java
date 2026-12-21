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
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /tphere <player>} asks the <b>player being brought</b> for the node of the world they are brought
 * into.
 *
 * <p>{@code Commandtphere:25} read {@code !user.isAuthorized("essence.worlds." + user.getWorld().getName())} — the
 * sender, in the world they are already standing in. That is wrong twice: the wrong player (the sender, not the mover)
 * and the wrong world (the sender's own, not the one the mover enters, though here they are the same world by
 * definition of the check). The two consequences are the two cases below: a sender who lacks the node for their own
 * world refused every bring, even for a player who holds it, and a sender who holds it brought anyone at all, including
 * a player who holds no node for that world.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so each case grants
 * what it needs on a real attachment and clears {@code Essence.TESTING} while the command runs. Teleports are refused
 * at {@code PreTeleportEvent}, the seam {@code TpHereRefusalTellsTheOperatorTest} uses: the mock server cannot carry a
 * move through, and the refusal is also what stops a passing case from depending on it.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TphereGateAsksTheMovedPlayerTest {

    private static final String DESTINATION = "tphereGateTo";
    private static final String DESTINATION_NODE = "essence.worlds." + DESTINATION;

    private Essence ess;
    private ServerMock server;
    private World from;
    private World destination;
    private Commandtphere command;
    private RecordingTeleports teleports;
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

        this.from = this.server.addSimpleWorld("tphereGateFrom");
        this.destination = this.server.addSimpleWorld(DESTINATION);

        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        ((Settings) this.ess.getSettings()).getConfig().setProperty("teleport-safety", false);

        this.command = new Commandtphere();
        this.command.setEssence(this.ess);
        this.teleports = new RecordingTeleports();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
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

    @BeforeEach
    public void forgetTeleports() {
        this.teleports.clear();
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
    public void aMoverWithoutTheDestinationNodeIsRefusedEvenWhenTheSenderHoldsIt() {
        final PlayerMock sender = this.online("tphereGateHolder", this.destination, true);
        final PlayerMock mover = this.online("tphereGateStuck", this.from, false);

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.runTphere(sender, mover),
                "the player being brought holds no node for " + DESTINATION + " and was brought in anyway, because the "
                        + "gate asked the sender, who holds it");
        assertEquals("noPerm", refused.getTlKey(),
                "the refusal came back as something other than the missing-permission answer: " + refused.getTlKey());
        assertEquals(0, this.teleports.attempted().size(),
                "a teleport was attempted for a player the gate refused: " + this.teleports.attempted());
    }

    @Test
    public void aMoverWithTheDestinationNodeIsBroughtEvenWhenTheSenderHoldsNothing() throws Exception {
        final PlayerMock sender = this.online("tphereGateBareHolder", this.destination, false);
        final PlayerMock mover = this.online("tphereGateAllowed", this.from, true);

        this.runTphere(sender, mover);

        assertTrue(this.teleports.attempted().contains(mover.getName()),
                "the player being brought holds " + DESTINATION_NODE + " and was refused, because the gate asked the "
                        + "sender, who holds nothing for their own world: attempted " + this.teleports.attempted());
    }

    private void runTphere(final PlayerMock sender, final PlayerMock mover) throws Exception {
        Essence.TESTING = false;
        try {
            this.command.run(this.server, this.ess.getUser(sender), "tphere", new String[]{mover.getName()});
        } catch (final NoChargeException deferred) {
            // /tphere ends this way once it has started the move; the dispatcher absorbs it, so the case does too.
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock online(final String name, final World world, final boolean destinationNode) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = world.getSpawnLocation();
        world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        if (destinationNode) {
            player.addAttachment(this.ess, DESTINATION_NODE, true);
        }
        this.created.add(player);
        return player;
    }

    /**
     * Records who was about to be brought and refuses the move, so nothing in these cases depends on a teleport this
     * mock server cannot carry through.
     */
    private static final class RecordingTeleports implements Listener {

        private final List<String> attempted = new ArrayList<>();

        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreTeleport(final PreTeleportEvent event) {
            this.attempted.add(event.getTeleportee().getName());
            event.setCancelled(true);
        }

        private List<String> attempted() {
            return this.attempted;
        }

        private void clear() {
            this.attempted.clear();
        }
    }
}
