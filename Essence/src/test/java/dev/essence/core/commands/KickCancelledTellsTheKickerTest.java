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

import dev.essence.api.v2.events.UserKickEvent;
import dev.essence.core.Essence;
import dev.essence.core.IUser;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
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
 * Pins what {@code /kick} tells the staffer when another plugin refuses the kick.
 *
 * <p>{@code Commandkick#run} returns on a cancelled {@code UserKickEvent} before {@code Player#kickPlayer}, before the
 * {@code playerKicked} log line and before the {@code essence.kick.notify} broadcast. Every other refusal on the same
 * path answers the sender - an exempt target speaks {@code kickExempt} and a vanished one is not even found - so the
 * branch that says nothing is the one a plugin chose. The staffer reads a silent command as a kick that happened, and
 * the player they meant to remove is still standing in front of them.
 *
 * <p>The refusal is scripted through the event, and the case proves the event was delivered and cancelled before it
 * says anything about the reply, so a fixture that never fired cannot be read as the defect. The fixture matches the
 * refused player on either side of the event: {@code Commandkick} builds the event as {@code (sender, target, reason)}
 * while the constructor names its parameters {@code (kicked, kicker, reason)}, so which getter holds the player whose
 * kick was refused is a question for its own unit, not this one.
 *
 * <p>The silence is deliberate on the record side: nothing in the plugin logs a kick attempt today, and a plugin that
 * cancels kicks usually cancels for a whole class of player, so an attempt log would be the noise this family exists
 * to remove. What is pinned here is that the cancel keeps its silence on the broadcast, and gains exactly one
 * sentence for the staffer.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class KickCancelledTellsTheKickerTest {

    private ServerMock server;
    private Essence ess;
    private Commandkick command;
    private RefusingKicks refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("kickCancelledWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandkick();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingKicks();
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
    public void applyRealPermissions() {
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
    public void aRefusedKickIsAnnouncedAndThePlayerStays() throws Exception {
        final PlayerMock target = this.server.addPlayer("kickCancelledTarget");
        final PlayerMock staffer = this.server.addPlayer("kickCancelledStaffer");
        final PlayerMock watcher = this.server.addPlayer("kickCancelledWatcher");
        this.attachments.add(watcher.addAttachment(this.ess, "essence.kick.notify", true));
        final User stafferUser = this.ess.getUser(staffer);
        this.refusals.refuse(target.getName());
        this.drain(staffer);
        this.drain(watcher);

        this.command.run(this.server, stafferUser, "kick", new String[] {target.getName(), "spam"});

        assertTrue(this.refusals.sawAnEvent(),
                "the harness never received a UserKickEvent, so this case cannot show what a refused /kick says"
                        + " - nothing was refused and nothing was announced");
        assertTrue(target.isOnline(),
                "the harness never refused the kick - the target was disconnected - so this case cannot show what a"
                        + " refused /kick says");
        final String said = this.drain(staffer);
        assertTrue(said.contains("another plugin refused it"),
                "/kick was refused by another plugin and the staffer was told nothing, so they believe the player was"
                        + " removed from the server while that player is still standing in front of them. Said: ["
                        + said + "]");
        final String heard = this.drain(watcher);
        assertFalse(heard.contains(target.getName()),
                "a refused kick still broadcast the playerKicked notice, so the server reads a kick that never"
                        + " happened: a false record is worse than a missing one. Heard: [" + heard + "]");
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

    /** Refuses the named player's kick the way another plugin would, through the cancellable event. */
    private static final class RefusingKicks implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onUserKick(final UserKickEvent event) {
            this.events++;
            if (this.isRefused(event.getKicked()) || this.isRefused(event.getKicker())) {
                event.setCancelled(true);
            }
        }

        private boolean isRefused(final IUser user) {
            return user != null && user.getBase() != null && this.refused.contains(user.getBase().getName());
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
