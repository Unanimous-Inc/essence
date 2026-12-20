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
import dev.essence.legacy.api.events.teleport.TeleportWarmupEvent;
import org.bukkit.Location;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /tpa} tells the sender when the target accepts automatically and the teleport is refused.
 *
 * <p>{@code Commandtpa}'s auto-accept branch builds {@code getNewExceptionFuture} - which reports failures only - and
 * announces the accept inside {@code thenAccept(success -> ...)}, so a refusal (a cancelled
 * {@code TeleportWarmupEvent}, answered synchronously with {@code false}) reaches nobody. The sender's screen says
 * nothing at all while the target's auto-accept silently did not happen.</p>
 *
 * <p>The success arm is unexercised here: a {@code PlayerTarget} teleport does not complete in this suite, so what
 * happens when the auto-accept succeeds is read, not run.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TpaAutoRefusedTest {

    private Essence ess;
    private ServerMock server;
    private WorldMock world;
    private Commandtpa command;
    private CancelWarmups canceller;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("tpaAutoWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandtpa();
        this.command.setEssence(this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void restore() {
        Essence.TESTING = true;
        if (this.canceller != null) {
            HandlerList.unregisterAll(this.canceller);
            this.canceller = null;
        }
    }

    @Test
    public void aRefusedAutoAcceptIsStillAnswered() {
        Essence.TESTING = false;
        final User target = this.user("tpaAutoTarget", 10.5, 64.0, 20.5);
        final User requester = this.user("tpaAutoRequester", -30.5, 70.0, 5.5);
        target.setAutoTeleportEnabled(true);

        this.canceller = new CancelWarmups();
        this.server.getPluginManager().registerEvents(this.canceller, this.ess);
        this.send(requester, target);

        final String heard = this.messages(requester);
        assertFalse(heard.contains("Request sent to"),
                "the harness never reached the auto-accept branch - the request was queued instead - so this case"
                        + " cannot be read as one about an automatic accept. The sender was told: [" + heard + "]");
        assertTrue(heard.contains("did not happen"),
                "the target accepted automatically and the teleport was refused, and the sender was told nothing:"
                        + " Commandtpa answers only the success branch of the future it hands the teleport, so a"
                        + " refused auto-accept leaves the sender waiting for a teleport that will not come. The"
                        + " sender was told: [" + heard + "]");
    }

    private User user(final String name, final double x, final double y, final double z) {
        final PlayerMock player = this.server.addPlayer(name);
        final Location at = new Location(this.world, x, y, z);
        this.world.loadChunk(at.getBlockX() >> 4, at.getBlockZ() >> 4);
        player.teleport(at);
        player.addAttachment(this.ess, "essence.tpa", true);
        player.addAttachment(this.ess, "essence.tpaccept", true);
        return this.ess.getUser(player);
    }

    private void send(final User requester, final User target) {
        try {
            this.command.run(this.server, requester, "tpa", new String[] {target.getName()});
        } catch (final NoChargeException ignored) {
            // The auto-accept defers its charge to the teleport.
        } catch (final Exception ex) {
            throw new AssertionError("the request failed before it reached the teleport: " + ex, ex);
        }
        for (int tick = 0; tick < 60; tick++) {
            this.server.getScheduler().performTicks(1);
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private String messages(final User user) {
        final StringBuilder said = new StringBuilder();
        String next = ((PlayerMock) user.getBase()).nextMessage();
        while (next != null) {
            said.append(org.bukkit.ChatColor.stripColor(next)).append('\n');
            next = ((PlayerMock) user.getBase()).nextMessage();
        }
        return said.toString();
    }

    private static final class CancelWarmups implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onWarmup(final TeleportWarmupEvent event) {
            event.setCancelled(true);
        }
    }
}
