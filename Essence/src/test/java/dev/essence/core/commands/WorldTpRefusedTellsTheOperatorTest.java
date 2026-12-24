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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /world tp <player> <world>} tells the operator when the move is refused.
 *
 * <p>{@code Commandworld#teleport} answers {@code worldTpDone} as soon as it hands the teleport on, before the async
 * move has resolved, so an operator whose move another plugin refused reads that the player was moved and never
 * hears otherwise. The traveller reads {@code teleportRefused} from the future, but the operator who typed the command
 * has no other signal.
 *
 * <p>A companion case keeps the success line: the fix must delay it to a completed move, not delete it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldTpRefusedTellsTheOperatorTest {

    private ServerMock server;
    private Essence ess;
    private World sourceWorld;
    private World destinationWorld;
    private Commandworld command;
    private RefusingPreTeleports refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.sourceWorld = this.server.addSimpleWorld("worldTpSource");
        this.destinationWorld = this.server.addSimpleWorld("worldTpDestination");
        this.command = new Commandworld();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingPreTeleports();
        this.server.getPluginManager().registerEvents(this.refusals, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.refusals != null) {
            HandlerList.unregisterAll(this.refusals);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.refusals.clear();
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void aRefusedWorldTeleportOfAnotherPlayerTellsTheOperator() throws Exception {
        final PlayerMock target = this.playableTarget("worldTpRefusedTarget");
        final PlayerMock operator = this.operator("worldTpRefusedOperator");
        final User operatorUser = this.ess.getUser(operator);
        this.refusals.refuse(target.getName());
        this.drain(target);
        this.drain(operator);

        this.command.run(this.server, operatorUser, "world",
                new String[] {"tp", target.getName(), this.destinationWorld.getName()});

        assertEquals(this.sourceWorld.getName(), target.getLocation().getWorld().getName(),
                "the harness never refused the teleport - the target moved - so this case cannot show what a "
                        + "refused /world tp says");
        assertTrue(this.refusals.sawEvent(),
                "the harness never received a PreTeleportEvent, so this case cannot show what a refused /world tp says");
        final String operatorHeard = this.drainUntil(operator, "did not happen");
        assertFalse(operatorHeard.contains("Teleported"),
                "the operator typed /world tp <player> <world> and the move was refused, yet the operator read that "
                        + "the player had been teleported: [" + operatorHeard + "]");
        assertTrue(operatorHeard.contains("did not happen"),
                "the operator typed /world tp <player> <world> and the move was refused, yet the operator was told "
                        + "nothing, so they cannot tell it from a move that worked: [" + operatorHeard + "]");
    }

    @Test
    public void aSuccessfulWorldTeleportStillTellsTheOperator() throws Exception {
        final PlayerMock target = this.playableTarget("worldTpMovedTarget");
        final PlayerMock operator = this.operator("worldTpMovedOperator");
        final User operatorUser = this.ess.getUser(operator);
        this.refusals.clear();
        this.drain(target);
        this.drain(operator);

        this.command.run(this.server, operatorUser, "world",
                new String[] {"tp", target.getName(), this.destinationWorld.getName()});

        this.awaitWorld(target, this.destinationWorld);
        assertEquals(this.destinationWorld.getName(), target.getLocation().getWorld().getName(),
                "the harness never moved the target - the world switch did not happen - so this case cannot show "
                        + "what a completed /world tp says");
        final String operatorHeard = this.drainUntil(operator, "Teleported");
        assertTrue(operatorHeard.contains("Teleported") && operatorHeard.contains(this.destinationWorld.getName()),
                "a /world tp that did complete told the operator nothing, so the success line cannot be trusted "
                        + "either way: [" + operatorHeard + "]");
    }

    private PlayerMock playableTarget(final String name) {
        final PlayerMock target = this.server.addPlayer(name);
        target.teleport(new Location(this.sourceWorld, 12.5, 64.0, 12.5));
        target.setGameMode(GameMode.CREATIVE);
        target.setAllowFlight(true);
        this.ess.getUser(target);
        return target;
    }

    private PlayerMock operator(final String name) {
        final PlayerMock operator = this.server.addPlayer(name);
        this.attachments.add(operator.addAttachment(this.ess, "essence.world.others", true));
        return operator;
    }

    private void awaitWorld(final PlayerMock player, final World world) {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            if (world.equals(player.getWorld())) {
                return;
            }
            // The async teleport steps through the scheduler, which MockBukkit only advances when asked to.
            this.server.getScheduler().performTicks(1L);
            if (world.equals(player.getWorld())) {
                return;
            }
            try {
                Thread.sleep(20L);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    private String drainUntil(final PlayerMock player, final String wanted) {
        final StringBuilder said = new StringBuilder();
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            said.append(this.drain(player));
            if (said.indexOf(wanted) >= 0) {
                said.append(this.drain(player));
                return said.toString();
            }
            try {
                Thread.sleep(20L);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                return said.toString();
            }
        }
        return said.toString();
    }

    /** Refuses the named player's teleport at the pre-teleport seam, the way any protection plugin does. */
    private static final class RefusingPreTeleports implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreTeleport(final PreTeleportEvent event) {
            this.events++;
            if (event.getTeleportee() != null && event.getTeleportee().getBase() != null
                    && this.refused.contains(event.getTeleportee().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private boolean sawEvent() {
            return this.events > 0;
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        private void clear() {
            this.refused.clear();
            this.events = 0;
        }
    }
}
