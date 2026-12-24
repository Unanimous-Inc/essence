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
 * Pins what {@code /tpr <location> <player>} tells a player operator when the move is refused.
 *
 * <p>The player form announces {@code tprOtherUser} before the random location is resolved and before the move has
 * happened, and sends nothing on a refusal, so the operator reads that the player was sent to a random location when
 * the player never left. The traveller reads {@code teleportRefused} from the future; the operator has no other
 * signal.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TprPlayerRefusalTellsTheOperatorTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtpr command;
    private RefusingPreTeleports refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("tprPlayerWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.ess.getRandomTeleport().setCenter("wild", new Location(this.world, 0.5, 64.0, 0.5));
        this.command = new Commandtpr();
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
    public void aRefusedPlayerRandomTeleportOfAnotherPlayerTellsTheOperator() throws Exception {
        final PlayerMock target = this.server.addPlayer("tprPlayerTarget");
        target.teleport(new Location(this.world, 30.5, 64.0, 30.5));
        target.setGameMode(GameMode.CREATIVE);
        target.setAllowFlight(true);
        this.ess.getUser(target);
        final PlayerMock operator = this.server.addPlayer("tprPlayerOperator");
        this.attachments.add(operator.addAttachment(this.ess, "essence.tpr", true));
        this.attachments.add(operator.addAttachment(this.ess, "essence.tpr.others", true));
        final User operatorUser = this.ess.getUser(operator);
        this.ess.getRandomTeleport().getCachedLocations("wild")
                .add(new Location(this.world, 60.5, 64.0, 60.5));
        this.refusals.refuse(target.getName());
        this.drain(target);
        this.drain(operator);

        try {
            this.command.run(this.server, operatorUser, "tpr", new String[] {"wild", target.getName()});
        } catch (final NoChargeException endsTheCommand) {
            // /tpr always ends by throwing this; the dispatcher swallows it, and a test that calls run directly has
            // to do the same or it reports the command's normal exit as a failure.
        }

        assertEquals(30.5, target.getLocation().getX(), 0.001,
                "the harness never refused the teleport - the target moved - so this case cannot show what a refused "
                        + "/tpr <location> <player> says");
        assertTrue(this.refusals.sawEvent(),
                "the harness never received a PreTeleportEvent, so this case cannot show what a refused"
                        + " /tpr <location> <player> says");
        final String said = this.drainUntil(operator, "did not happen");
        assertFalse(said.contains("to a random location"),
                "the operator typed /tpr <location> <player> and the move was refused, yet the operator read that "
                        + "the player was sent to a random location: [" + said + "]");
        assertTrue(said.contains("did not happen"),
                "the operator typed /tpr <location> <player> and the move was refused, yet the operator was told "
                        + "nothing, so they cannot tell it from a move that worked: [" + said + "]");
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
