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

import dev.essence.api.v2.events.WarpModifyEvent;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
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

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /delwarp <warp>} tells the sender when another plugin refuses the deletion.
 *
 * <p>{@code Commanddelwarp} returns on a cancelled {@code WarpModifyEvent} before {@code removeWarp} and before any
 * reply, so the operator reads nothing at all and is left believing the warp is gone. Nothing else records the
 * attempt either: the only warp line the server prints is {@code deleteWarp}, and that is a success claim. A warp is
 * the one thing a whole server's players use by name, so a moderator who believes it deleted is a moderator who will
 * not look for why it is still there.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class DelWarpCancelledTellsTheSenderTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commanddelwarp command;
    private RefusingWarpDeletes refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("delWarpWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commanddelwarp();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingWarpDeletes();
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
    public void aRefusedDeleteIsAnnouncedAndTheWarpStays() throws Exception {
        final PlayerMock operator = this.server.addPlayer("delWarpRefuseSender");
        operator.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        this.attachments.add(operator.addAttachment(this.ess, "essence.delwarp", true));
        final User user = this.ess.getUser(operator);
        this.ess.getWarps().setWarp("market", new Location(this.world, 10.5, 64.0, -30.5));
        this.refusals.refuse("market");
        this.drain(operator);

        this.command.run(this.server, user, "delwarp", new String[] {"market"});

        assertTrue(this.ess.getWarps().isWarp("market"),
                "the harness never refused the deletion - the warp is gone - so this case cannot show what a refused"
                        + " /delwarp says");
        final String said = this.drain(operator);
        assertTrue(said.contains("another plugin refused it"),
                "/delwarp <warp> was refused by another plugin and the operator was told nothing, so they believe the"
                        + " warp is gone while every player still warps to it. Said: [" + said + "]");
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

    /** Refuses the named warp's deletion the way another plugin would, through the cancellable event. */
    private static final class RefusingWarpDeletes implements Listener {
        private final Set<String> refused = new HashSet<>();

        @EventHandler(priority = EventPriority.LOWEST)
        public void onWarpModify(final WarpModifyEvent event) {
            if (event.getCause() == WarpModifyEvent.WarpModifyCause.DELETE
                    && this.refused.contains(event.getWarpName())) {
                event.setCancelled(true);
            }
        }

        private void refuse(final String warpName) {
            this.refused.add(warpName);
        }

        private void clear() {
            this.refused.clear();
        }
    }
}
