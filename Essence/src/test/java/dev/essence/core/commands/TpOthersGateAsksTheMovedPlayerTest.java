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
 * Pins that {@code /tp <player> <toPlayer>} asks the **moved** player for the node of the world they are sent into.
 *
 * <p>{@code Commandtp:124} reads {@code !user.isAuthorized("essence.worlds." + toPlayer.getWorld().getName())} — the
 * operator, in the destination world — while the player who travels is {@code target}. The single-argument branch at
 * {@code :43} asks the mover correctly, so the two branches of one command disagree: an operator can send a player into
 * a world that player may not enter, and an operator who lacks the node for the destination cannot send a player who
 * holds it. The operator's own gate, {@code essence.tp.others}, is unchanged and is granted in both cases, so the only
 * thing under test is the world node.</p>
 *
 * <p>{@code User.isAuthorized} answers false for every node while {@code Essence.TESTING} is set, so every node is
 * granted on a real attachment and {@code Essence.TESTING} is cleared while the command runs. Teleports are refused at
 * {@code PreTeleportEvent}, the seam {@code CommandtpposTest} uses, and a {@code NoChargeException} from the command is
 * taken as its normal exit the way the dispatcher takes it.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpOthersGateAsksTheMovedPlayerTest {

    private static final String DESTINATION_NODE = "essence.worlds.tpOthersDest";

    private Essence ess;
    private ServerMock server;
    private World fromWorld;
    private World destination;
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

        this.fromWorld = this.server.addSimpleWorld("tpOthersFrom");
        this.destination = this.server.addSimpleWorld("tpOthersDest");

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
    public void aMovedPlayerWhoHoldsTheDestinationNodeIsSentEvenWhenTheOperatorDoesNot() {
        final PlayerMock operator = this.operator("tpOthersBareOperator", false);
        final PlayerMock moved = this.online("tpOthersAllowed", this.fromWorld, true);
        final PlayerMock toPlayer = this.online("tpOthersDestPlayer", this.destination, false);

        assertDoesNotThrow(() -> this.runTp(operator, moved, toPlayer),
                "the operator was refused because they hold no node for the destination world, though the player "
                        + "being moved holds it");
    }

    @Test
    public void aMovedPlayerWithoutTheDestinationNodeIsRefused() {
        final PlayerMock operator = this.operator("tpOthersOperator", true);
        final PlayerMock moved = this.online("tpOthersStuck", this.fromWorld, false);
        final PlayerMock toPlayer = this.online("tpOthersDestBare", this.destination, false);

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.runTp(operator, moved, toPlayer),
                "a player was sent into a world they hold no node for, because the gate asked the operator instead of "
                        + "the player being moved");
        assertEquals("noPerm", refused.getTlKey(),
                "the refusal came back as something other than the missing-permission answer: " + refused.getTlKey());
    }

    private void runTp(final PlayerMock operator, final PlayerMock moved, final PlayerMock toPlayer) throws Exception {
        final Commandtp command = new Commandtp();
        command.setEssence(this.ess);
        Essence.TESTING = false;
        try {
            command.run(this.server, this.ess.getUser(operator), "tp",
                    new String[]{moved.getName(), toPlayer.getName()});
        } catch (final NoChargeException deferred) {
            // /tp ends this way once it has started the move; the dispatcher absorbs it, so the case does too.
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock operator(final String name, final boolean destinationNode) {
        final PlayerMock player = this.online(name, this.fromWorld, destinationNode);
        player.addAttachment(this.ess, "essence.tp.others", true);
        return player;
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
