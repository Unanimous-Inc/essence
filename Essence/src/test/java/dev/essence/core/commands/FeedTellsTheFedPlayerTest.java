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
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /feed <player>} tells the player it was done to.
 *
 * <p>{@code Commandfeed#updatePlayer} feeds the target and sends {@code feedOther} to the sender — and nothing at all to
 * the target. {@code /heal}, its sibling in the same family, sends {@code heal} to the player it healed and
 * {@code healOther} to the staffer; the food bar refilling is the only thing that tells the fed player anything, and a
 * staffer feeding someone who is already full produces no visible change at all.</p>
 *
 * <p>The case asserts both halves: the staffer is told they fed the target, so the run is proved to have happened, and
 * the target is told. {@code Essence.TESTING} is cleared around the dispatch, because the TESTING override makes every
 * authorization fail.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class FeedTellsTheFedPlayerTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("feedTellsWorld");

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void clearTesting() {
        Essence.TESTING = false;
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
    public void theFedPlayerIsToldAndSoIsTheStaffer() {
        final PlayerMock staffer = this.player("feedStaffer");
        this.grant(staffer, "essence.feed");
        this.grant(staffer, "essence.feed.others");
        final PlayerMock target = this.player("feedTarget");
        target.setFoodLevel(3);
        this.drain(staffer);
        this.drain(target);

        this.server.dispatchCommand(staffer, "feed " + target.getName());

        final String toStaffer = this.drain(staffer);
        assertTrue(toStaffer.contains("You satiated the appetite of feedTarget"),
                "the staffer was not told they fed anyone, so this case cannot show what the run did: "
                        + "[" + toStaffer + "]");
        final String toTarget = this.drain(target);
        assertTrue(toTarget.contains("Your appetite was sated"),
                "a player fed by a staffer was told nothing at all: the command sends its sentence to the sender only,"
                        + " and the refilling food bar is the only evidence the target has — which a staffer feeding an"
                        + " already-full player leaves with no word and no change. /heal already answers the player it"
                        + " healed; /feed does not. The player was told: [" + toTarget + "]");
    }

    private PlayerMock player(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.setGameMode(GameMode.CREATIVE);
        player.setAllowFlight(true);
        player.teleport(new Location(this.world, 4.5, 64.0, 4.5));
        return player;
    }

    private void grant(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
