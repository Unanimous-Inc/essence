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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the console form of {@code /tp <player> <toPlayer>} answers a refused move to the console that typed it.
 *
 * <p>This branch has one future for both parties: {@code getNewTeleportFuture(target, sender, ...)} tells the moved
 * player {@code teleportRefused}, and the console reads nothing on either outcome - so a refusal and a move that
 * worked are the same silence to the operator.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpToPlayerConsoleRefusalTellsTheOperatorTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtp command;
    private RefusingTeleports teleports;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tpToPlayerConsoleWorld");
        this.command = new Commandtp();
        this.command.setEssence(this.ess);
        this.teleports = new RefusingTeleports();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.teleports != null) {
            HandlerList.unregisterAll(this.teleports);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNode() {
        Essence.TESTING = false;
        this.teleports.clear();
        this.drainConsole();
    }

    @Test
    public void aRefusedConsoleMoveToAPlayerTellsTheConsoleOperator() throws Exception {
        final PlayerMock target = this.player("tpConsoleTarget", 12.5, 64.0, 8.5);
        final PlayerMock destination = this.player("tpConsoleDest", -40.5, 70.0, 33.5);
        final Location before = target.getLocation();
        this.teleports.refuse(target.getName());
        this.drain(target);

        this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "tp",
                new String[] {target.getName(), destination.getName()});

        assertEquals(before, target.getLocation(),
                "the harness never refused the move - the player moved - so this case cannot show what a refused"
                        + " teleport says");
        final String targetHeard = this.drain(target);
        assertTrue(targetHeard.contains("did not happen"),
                "the moved player was not told that the teleport was refused: [" + targetHeard + "]");
        final String operatorHeard = this.drainConsole();
        assertTrue(operatorHeard.contains("did not happen"),
                "the console typed /tp <player> <toPlayer> and the move was refused, yet the console was told"
                        + " nothing, so the operator cannot tell the refusal from a move that worked: ["
                        + operatorHeard + "]");
    }

    private PlayerMock player(final String name, final double x, final double y, final double z) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = new Location(this.world, x, y, z);
        this.world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        return player;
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

    private String drainConsole() {
        final StringBuilder said = new StringBuilder();
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) this.server.getConsoleSender();
        String next = console.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = console.nextMessage();
        }
        return said.toString();
    }

    /**
     * Refuses the teleport the way another plugin would: a cancelled {@code PreTeleportEvent} answers the future with
     * false, which is the refusal this case is about.
     */
    private static final class RefusingTeleports implements Listener {
        private volatile String refused;

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            if (event.getTeleportee().getBase().getName().equals(this.refused)) {
                event.setCancelled(true);
            }
        }

        private void refuse(final String playerName) {
            this.refused = playerName;
        }

        private void clear() {
            this.refused = null;
        }
    }
}
