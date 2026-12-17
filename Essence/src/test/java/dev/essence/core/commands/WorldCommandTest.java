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
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins what {@code /world} answers when the world it is asked for is not there: the refusal names the world, a
 * number past the loaded list is refused instead of read as a name, and a number inside the list still switches.
 *
 * <p>An all-digit argument is read by {@code Essence#getWorld} as an index into {@code Server#getWorlds}, so the
 * three cases are the same lookup answered three ways. The teleport target is read from {@link PreTeleportEvent}, as
 * in {@code WarpCommandsTest}: the event carries the world the command resolved, before teleport safety has a chance
 * to move the player somewhere else.</p>
 *
 * <p>One server and one plugin load for the class, as in {@code CommandtpposTest}: enabling Essence registers the
 * whole command and permission set, and repeating that per test method exhausts the test worker heap.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldCommandTest {

    private ServerMock server;
    private Essence ess;
    private World firstWorld;
    private World secondWorld;
    private PlayerMock player;
    private Commandworld command;
    private TeleportRecorder recorder;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.firstWorld = this.server.addSimpleWorld("worldCommandFirst");
        this.secondWorld = this.server.addSimpleWorld("worldCommandSecond");

        // /world reads the sender's own world for the nether scale factor, and LocationUtil fills its hollow-block
        // set from Material#isTransparent only while Essence.TESTING is false, so every block reads as damaging on
        // this server. The creative-and-flying short circuit is the supported way past that, as in
        // HomeCommandsTest, and the safety of the destination is not what this class tests.
        this.player = this.server.addPlayer("worldUser");
        this.player.setGameMode(GameMode.CREATIVE);
        this.player.setAllowFlight(true);
        this.ess.getUser(this.player);

        this.recorder = new TeleportRecorder();
        this.server.getPluginManager().registerEvents(this.recorder, this.ess);

        this.command = new Commandworld();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetPlayer() {
        this.recorder.clear();
        this.player.teleport(new Location(this.firstWorld, 8.5, 64.0, 8.5));
        this.player.clearTeleported();
        this.drainMessages();
    }

    @Test
    public void anUnknownWorldIsRefusedByName() throws Exception {
        this.runWorld("nowhere");

        final String messages = this.drainMessages();
        assertTrue(messages.contains("nowhere"),
            "Commandworld.java:41-44 refused an argument Essence#getWorld could not resolve without naming it, so the "
                + "sender cannot tell a typo from a world that exists on disk but is not loaded. The refusal has to "
                + "carry the argument back: messages were: " + messages);
        assertFalse(this.player.hasTeleported(),
            "Commandworld.java:45 ends the refusal with NoChargeException before the teleport at Commandworld.java:67; "
                + "a moved player means the refusal was skipped");
        assertEquals(this.firstWorld.getName(), this.player.getWorld().getName(),
            "an unknown world must leave the sender where they were, not in whatever world the lookup fell back to");
        assertTrue(this.recorder.preTeleports().isEmpty(),
            "no teleport may be handed to AsyncTeleport for a world the server does not have");
    }

    @Test
    public void anIndexPastTheLoadedWorldListIsRefusedWithoutACrash() throws Exception {
        final String index = Integer.toString(this.server.getWorlds().size() + 3);
        assertNull(this.ess.getWorld(index),
            "Essence#getWorld answers nothing for an index past Server#getWorlds and falls back to a name lookup, "
                + "which is what makes '" + index + "' a refusal instead of a world");

        this.runWorld(index);

        final String messages = this.drainMessages();
        assertTrue(messages.contains(index),
            "Commandworld.java:41-44 has to answer an out-of-range index with a message that names the argument; a "
                + "silent path here is the one that left the player unmatched to any world: messages were: " + messages);
        assertFalse(this.player.hasTeleported(),
            "Commandworld.java:45 ends the refusal with NoChargeException; reaching Commandworld.java:67 with an "
                + "unresolved index would move the player into a world they did not name");
        assertEquals(this.firstWorld.getName(), this.player.getWorld().getName(),
            "an index past the end of Server#getWorlds leaves the sender where they were");
    }

    @Test
    public void anIndexInsideTheLoadedWorldListStillSwitchesWorld() throws Exception {
        final int index = this.server.getWorlds().indexOf(this.secondWorld);
        assertTrue(index > 0,
            "the second world has to sit past index 0 for a numeric argument to prove the index rule at all");

        this.runWorld(Integer.toString(index));

        final PreTeleportEvent teleport = this.awaitPreTeleport();
        assertEquals(this.secondWorld.getName(), teleport.getTarget().getLocation().getWorld().getName(),
            "Essence#getWorld reads an all-digit argument as an index into Server#getWorlds, and Commandworld.java:63 "
                + "builds the target in the world that lookup answered; resolving the digits as a name instead would "
                + "refuse a world the server has");
    }

    /**
     * Runs /world and swallows the {@code NoChargeException} the command always ends with: it is the signal the
     * dispatcher reads as "no charge taken", and only surfaces when {@code run} is called directly.
     */
    private void runWorld(final String... args) throws Exception {
        try {
            this.command.run(this.server, this.ess.getUser(this.player), "world", args);
        } catch (final NoChargeException expected) {
            // the command completed; the teleport or the refusal has already been handed on
        }
    }

    private String drainMessages() {
        final StringBuilder builder = new StringBuilder();
        String message = this.player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = this.player.nextMessage();
        }
        return builder.toString();
    }

    /**
     * The teleport the command handed to {@code AsyncTeleport}, which may arrive after {@code run} returns: the
     * warmup and chunk futures run through the scheduler.
     */
    private PreTeleportEvent awaitPreTeleport() {
        final long deadline = System.currentTimeMillis() + 5000L;
        while (System.currentTimeMillis() < deadline) {
            if (!this.recorder.preTeleports().isEmpty()) {
                return this.recorder.preTeleports().get(0);
            }
            try {
                Thread.sleep(20L);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the teleport the command resolved");
            }
        }
        return fail("no teleport was handed to AsyncTeleport within five seconds");
    }

    /** Records the teleport targets {@code AsyncTeleport} resolves, so a case can name the world it was given. */
    public static class TeleportRecorder implements Listener {
        private final List<PreTeleportEvent> preTeleports = Collections.synchronizedList(new ArrayList<PreTeleportEvent>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.preTeleports.add(event);
        }

        public void clear() {
            this.preTeleports.clear();
        }

        public List<PreTeleportEvent> preTeleports() {
            return new ArrayList<>(this.preTeleports);
        }
    }
}
