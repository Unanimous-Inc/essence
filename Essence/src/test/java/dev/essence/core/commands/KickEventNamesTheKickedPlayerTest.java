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
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Pins which side of {@link UserKickEvent} names the player being kicked.
 *
 * <p>The constructor declares {@code (kicked, kicker, reason)}, and {@code Commandkick} built the event as
 * {@code (user, target, reason)} with {@code user} the actor. So {@code getKicked()} answered with the moderator,
 * {@code getKicker()} with the player they were removing, and for a console kick - where the actor is {@code null} -
 * {@code getKicked()} was {@code null} itself. Any plugin inspecting {@code getKicked()} to decide about a kick read
 * the wrong player, and every console kick handed it nothing to read.
 *
 * <p>Both halves are asserted because they fail for different reasons: a listener that compares the kicked player to
 * an exemption list reads the wrong name, and a listener that dereferences it throws on every console kick.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class KickEventNamesTheKickedPlayerTest {

    private ServerMock server;
    private Essence ess;
    private Commandkick command;
    private CapturingKicks capture;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("kickEventWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandkick();
        this.command.setEssence(this.ess);
        this.capture = new CapturingKicks();
        this.server.getPluginManager().registerEvents(this.capture, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.capture != null) {
            HandlerList.unregisterAll(this.capture);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void clearTheCapture() {
        this.capture.clear();
    }

    @AfterEach
    public void restoreTesting() {
        Essence.TESTING = true;
    }

    @Test
    public void aPlayerKickNamesTheTargetAsTheKickedPlayer() throws Exception {
        final PlayerMock target = this.server.addPlayer("kickEventTarget");
        final PlayerMock staffer = this.server.addPlayer("kickEventStaffer");
        final User stafferUser = this.ess.getUser(staffer);

        this.command.run(this.server, stafferUser, "kick", new String[] {target.getName(), "spam"});

        assertEquals(1, this.capture.size(), "the kick never reached a UserKickEvent, so this case cannot say which"
                + " side of it names whom");
        final UserKickEvent event = this.capture.first();
        assertNotNull(event.getKicked(), "/kick handed UserKickEvent a null kicked player, so a listener reading"
                + " getKicked() has nobody to compare an exemption against");
        assertEquals(target.getName(), event.getKicked().getName(),
                "getKicked() answered with the moderator instead of the player being kicked - Commandkick builds the"
                        + " event as (user, target, reason) against a constructor that declares (kicked, kicker, reason)"
                        + " - so every plugin inspecting getKicked() inspects the wrong player");
        assertNotNull(event.getKicker(), "/kick handed UserKickEvent no kicker although a player sent the command");
        assertEquals(staffer.getName(), event.getKicker().getName(),
                "getKicker() answered with the player being kicked instead of the moderator who sent the command");
    }

    @Test
    public void aConsoleKickNamesTheTargetAndHasNoActor() throws Exception {
        final PlayerMock target = this.server.addPlayer("kickEventConsoleTarget");
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());

        this.command.run(this.server, console, "kick", new String[] {target.getName(), "spam"});

        assertEquals(1, this.capture.size(), "the console kick never reached a UserKickEvent, so this case cannot say"
                + " what a listener is handed when the server runs /kick");
        final UserKickEvent event = this.capture.first();
        assertNotNull(event.getKicked(), "a console kick handed getKicked() null, so every plugin that reads it - an"
                + " exemption check, a punishment log - throws a NullPointerException for kicks the server issues");
        assertEquals(target.getName(), event.getKicked().getName(),
                "a console kick named the wrong player as kicked: getKicked() has to be the player the server removes,"
                        + " whatever produced the event");
        assertNull(event.getKicker(), "a console kick reported an actor, so nothing downstream can tell a kick the"
                + " server issued from one a moderator issued");
    }

    /** Records every kick event the command fires, and refuses none of them. */
    private static final class CapturingKicks implements Listener {
        private final List<UserKickEvent> events = new ArrayList<>();

        @EventHandler(priority = EventPriority.MONITOR)
        public void onUserKick(final UserKickEvent event) {
            this.events.add(event);
        }

        private int size() {
            return this.events.size();
        }

        private UserKickEvent first() {
            return this.events.get(0);
        }

        private void clear() {
            this.events.clear();
        }
    }
}
