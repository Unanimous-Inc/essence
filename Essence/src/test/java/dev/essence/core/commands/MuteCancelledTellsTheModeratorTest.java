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
import dev.essence.legacy.api.events.MuteStatusChangeEvent;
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
 * Pins what {@code /mute} tells the moderator when another plugin refuses the silence.
 *
 * <p>{@code Commandmute#run} fires {@code MuteStatusChangeEvent} and wraps everything that follows - the write, the
 * moderator's line, the target's line, the log entry and the {@code essence.mute.notify} broadcast - in
 * {@code if (!event.isCancelled())}. A plugin that cancels the event therefore silences the command completely: the
 * moderator reads no line at all, which is what a command that never ran looks like, and has no way to tell a refused
 * mute from a typo'd name.
 *
 * <p>The refusal is scripted through the event and the case proves the silence really was refused before it says
 * anything about the reply, so a fixture that never fired cannot be read as the defect.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class MuteCancelledTellsTheModeratorTest {

    private ServerMock server;
    private Essence ess;
    private Commandmute command;
    private RefusingMutes refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("muteCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandmute();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingMutes();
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
    public void clearTheRefusals() {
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
    public void aRefusedMuteIsAnnouncedAndThePlayerStaysUnmuted() throws Exception {
        final PlayerMock target = this.server.addPlayer("muteCancelledTarget");
        final PlayerMock moderator = this.server.addPlayer("muteCancelledModerator");
        final User moderatorUser = this.ess.getUser(moderator);
        this.refusals.refuse(target.getName());
        this.drain(moderator);

        this.command.run(this.server, moderatorUser, "mute", new String[] {target.getName(), "spam"});

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a MuteStatusChangeEvent, so this case"
                + " cannot show what a refused /mute says");
        assertFalse(this.ess.getUser(target).getMuted(),
                "the harness never refused the mute - the player was silenced - so this case cannot show what a"
                        + " refused /mute says");
        final String said = this.drain(moderator);
        assertTrue(said.contains("another plugin refused it"),
                "/mute was refused by another plugin and the moderator was told nothing, so they believe the player was"
                        + " silenced and have no way to tell this from a name they mistyped. Said: [" + said + "]");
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

    /** Refuses the named player's mute the way another plugin would, through the cancellable event. */
    private static final class RefusingMutes implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onMuteStatusChange(final MuteStatusChangeEvent event) {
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
