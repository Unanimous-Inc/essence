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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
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

/**
 * Pins when {@code /tp <player> <target>} tells the player who was to move.
 *
 * <p>{@code Commandtp} announces {@code teleportAtoB} - "{0} teleported you to {1}." - to the player being moved
 * <em>before</em> the teleport is attempted, and never corrects it. The position branches in the same file
 * ({@code /tp x y z} and {@code /tp <player> x y z}) speak only once the future reports the move happened, and so does
 * the console's coordinate branch; the player-to-player branch and the console's player branch were left behind. So a
 * move another plugin cancels - a {@code PreTeleportEvent} refusal, an unsafe destination, a region that denies the
 * entry - leaves the moved player with a past-tense sentence about a teleport that never happened, and with nothing
 * telling them it was refused. This is the same door the coordinates branch was repaired at.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpToPlayerAnnouncedBeforeTheMoveTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtp command;
    private RefusingTeleports teleports;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tpToPlayerWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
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
    public void aRefusedMoveToAPlayerIsNotAnnouncedToThePlayerWhoStayed() throws Exception {
        final User moderator = this.moderator("tpToPlayerSender");
        final PlayerMock moved = this.player("tpToPlayerMoved", 12.5, 64.0, 8.5);
        final PlayerMock destination = this.player("tpToPlayerDest", -40.5, 70.0, 33.5);
        final Location before = moved.getLocation();
        this.teleports.refuse(moved.getName());
        this.drain(moved);

        try {
            this.command.run(this.server, moderator, "tp", new String[] {moved.getName(), destination.getName()});
        } catch (final NoChargeException ignored) {
            // The command answers the charge question through the teleport, which this case refuses.
        }

        assertEquals(before, moved.getLocation(),
                "the harness never refused the move - the player moved - so this case cannot show what a refused"
                        + " teleport says");
        final String said = this.drain(moved);
        assertFalse(said.contains("teleported you to"),
                "/tp <player> <target> told the player who stayed put that they had been teleported, before the move"
                        + " was attempted, and nothing corrected it when another plugin refused the teleport. Told: ["
                        + said + "]");
    }

    @Test
    public void aRefusedMoveToAPlayerFromTheConsoleIsNotAnnouncedToThePlayerWhoStayed() throws Exception {
        final PlayerMock moved = this.player("tpConsoleMoved", -6.5, 64.0, 44.5);
        final PlayerMock destination = this.player("tpConsoleDest", 18.5, 65.0, -12.5);
        final Location before = moved.getLocation();
        this.teleports.refuse(moved.getName());
        this.drain(moved);

        this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "tp",
                new String[] {moved.getName(), destination.getName()});

        assertEquals(before, moved.getLocation(),
                "the harness never refused the console's move - the player moved - so this case cannot show what a"
                        + " refused teleport says");
        final String said = this.drain(moved);
        assertFalse(said.contains("teleported you to"),
                "/tp <player> <target> from the console told the player who stayed put that they had been teleported,"
                        + " before the move was attempted, and nothing corrected it when another plugin refused the"
                        + " teleport. Told: [" + said + "]");
    }

    private User moderator(final String name) {
        final PlayerMock player = this.player(name, 30.5, 64.0, 30.5);
        this.attachments.add(player.addAttachment(this.ess, "essence.tp.others", true));
        return this.ess.getUser(player);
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

    /**
     * Refuses the teleport the way another plugin would: a cancelled {@code PreTeleportEvent} answers the future with
     * false, which is the refusal this case is about.
     */
    private static final class RefusingTeleports implements Listener {
        private final Set<String> refused = new HashSet<>();

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            if (this.refused.contains(event.getTeleportee().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        private void clear() {
            this.refused.clear();
        }
    }
}
