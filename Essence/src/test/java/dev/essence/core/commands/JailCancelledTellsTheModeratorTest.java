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
import dev.essence.legacy.api.events.JailStatusChangeEvent;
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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /togglejail} tells the moderator when another plugin refuses the sentence.
 *
 * <p>{@code Commandtogglejail#run} wraps both directions - jailing and releasing - in {@code if (!event.isCancelled())},
 * so a cancelled {@code JailStatusChangeEvent} silences the whole branch: no reply to the moderator, no line to the
 * player, no teleport and no log. Every other refusal on the same path names itself, so the branch a plugin chose is
 * the only silent one, and a moderator reads it as a command that never ran.
 *
 * <p>Both directions are pinned because they are two separate cancellable events on two separate code paths, and a fix
 * applied to the one someone noticed leaves the other silent. Each case proves the state did not change before it says
 * anything about the reply.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class JailCancelledTellsTheModeratorTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandtogglejail command;
    private RefusingJailChanges refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("jailCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.ess.getJails().setJail("cell", new Location(this.world, 3.5, 64.0, 3.5));
        this.command = new Commandtogglejail();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingJailChanges();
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
    public void aRefusedJailingIsAnnouncedAndThePlayerStaysFree() throws Exception {
        final PlayerMock player = this.server.addPlayer("jailCancelledTarget");
        final PlayerMock moderator = this.server.addPlayer("jailCancelledModerator");
        this.attachments.add(moderator.addAttachment(this.ess, "essence.togglejail", true));
        final User playerUser = this.ess.getUser(player);
        this.refusals.refuse(player.getName());
        this.drain(moderator);

        this.command.run(this.server, this.ess.getUser(moderator), "togglejail", new String[] {player.getName(), "cell"});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a JailStatusChangeEvent, so this case cannot"
                + " show what a refused /togglejail says");
        assertFalse(playerUser.isJailed(),
                "the harness never refused the sentence - the player is jailed - so this case cannot show what a"
                        + " refused /togglejail says");
        final String said = this.drain(moderator);
        assertTrue(said.contains("another plugin refused it"),
                "/togglejail was refused by another plugin and the moderator was told nothing, so they believe the"
                        + " player is serving a sentence they were never given. Said: [" + said + "]");
    }

    @Test
    public void aRefusedReleaseIsAnnouncedAndThePlayerStaysJailed() throws Exception {
        final PlayerMock player = this.server.addPlayer("jailCancelledReleaseTarget");
        final PlayerMock moderator = this.server.addPlayer("jailCancelledReleaseModerator");
        this.attachments.add(moderator.addAttachment(this.ess, "essence.togglejail", true));
        final User playerUser = this.ess.getUser(player);
        playerUser.setJailState(true, "cell", 0L, 0L);
        this.refusals.refuse(player.getName());
        this.drain(moderator);

        this.command.run(this.server, this.ess.getUser(moderator), "togglejail", new String[] {player.getName()});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a JailStatusChangeEvent, so this case cannot"
                + " show what a refused release says");
        assertTrue(playerUser.isJailed(),
                "the harness never refused the release - the player left the cell - so this case cannot show what a"
                        + " refused release says");
        final String said = this.drain(moderator);
        assertTrue(said.contains("another plugin refused it"),
                "the release was refused by another plugin and the moderator was told nothing, so they believe the"
                        + " player was let out of a cell they are still in. Said: [" + said + "]");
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

    /** Refuses the named player's jail changes the way another plugin would, through the cancellable event. */
    private static final class RefusingJailChanges implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onJailStatusChange(final JailStatusChangeEvent event) {
            this.events++;
            if (event.getAffected() != null && event.getAffected().getBase() != null
                    && this.refused.contains(event.getAffected().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private boolean sawAnEvent() {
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
