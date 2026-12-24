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
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /togglejail <player>} tells the moderator when the release teleport is refused.
 *
 * <p>The release lands before the move: {@code setJailState(false, ...)} clears the sentence and the prisoner reads
 * {@code jailReleasedPlayerNotify}, then the ride home goes through {@code getNewTeleportFuture(player, sender,
 * ...)}. The moderator's {@code jailReleased} line sits inside {@code if (success)}, so a refused teleport leaves the
 * moderator with silence - and, since the release itself did happen, with the opposite of what they were told.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class JailReleaseTeleportRefusalTellsTheModeratorTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtogglejail command;
    private RefusingTeleports teleports;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("jailReleaseWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.ess.getJails().setJail("cell", new Location(this.world, 3.5, 64.0, 3.5));
        this.command = new Commandtogglejail();
        this.command.setEssence(this.ess);
        this.teleports = new RefusingTeleports();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
        this.setSettingsField("forceDisableTeleportSafety", true);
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
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
    }

    @Test
    public void aRefusedReleaseTeleportTellsTheModeratorThePlayerIsOutAndTheMoveFailed() throws Exception {
        final PlayerMock moderator = this.server.addPlayer("jailReleaseModerator");
        this.attachments.add(moderator.addAttachment(this.ess, "essence.togglejail", true));
        final User moderatorUser = this.ess.getUser(moderator);
        final PlayerMock prisoner = this.server.addPlayer("jailReleaseTarget");
        final User prisonerUser = this.ess.getUser(prisoner);
        this.world.loadChunk(0, 0);
        prisoner.teleport(new Location(this.world, 20.5, 64.0, 20.5));
        this.drain(moderator);

        this.command.run(this.server, moderatorUser, "togglejail", new String[] {prisoner.getName(), "cell"});
        assertTrue(prisonerUser.isJailed(), "the fixture did not jail the player, so the release below proves nothing");
        this.teleports.refuse(prisoner.getName());
        this.drain(moderator);
        this.drain(prisoner);

        this.command.run(this.server, moderatorUser, "togglejail", new String[] {prisoner.getName()});

        assertFalse(prisonerUser.isJailed(),
                "the harness never released the player - the sentence still stands - so this case cannot show what a"
                        + " refused release teleport says");
        final String prisonerHeard = this.drain(prisoner);
        assertTrue(prisonerHeard.contains("did not happen"),
                "the released prisoner was not told that the teleport home was refused: [" + prisonerHeard + "]");
        final String moderatorHeard = this.drain(moderator);
        assertTrue(moderatorHeard.contains("unjailed"),
                "the release teleport was refused and the moderator reads nothing about the player being released, so"
                        + " the release reads as never attempted: [" + moderatorHeard + "]");
        assertTrue(moderatorHeard.contains("did not happen"),
                "the release teleport was refused and the moderator reads nothing about the move failing, so the"
                        + " player released with no ride home reads as a move that worked: [" + moderatorHeard + "]");
        assertTrue(moderatorHeard.indexOf("unjailed") < moderatorHeard.indexOf("did not happen"),
                "the moderator read the release and the refused move in the wrong order: [" + moderatorHeard + "]");
    }

    private void setSettingsField(final String name, final Object value) throws Exception {
        final Field field = this.ess.getSettings().getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(this.ess.getSettings(), value);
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
