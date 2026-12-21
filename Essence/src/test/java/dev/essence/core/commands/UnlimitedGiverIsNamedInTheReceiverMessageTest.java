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
 * Pins what {@code /unlimited <item> <player>} tells the player it was done to.
 *
 * <p>{@code Commandunlimited#toggleUnlimited} sends the giver's sentence to the receiver — {@code enableUnlimited}
 * reads "Giving unlimited amount of {item} to {player}" and {@code disableUnlimited} reads "Disabled unlimited placing
 * of {item} for {player}" — with no actor named. So the player who received a grant reads a third-person sentence in
 * which they appear as the recipient of something nobody is said to have given them, and the player who lost one is
 * told it happened with no one named at all. {@code /skull} answers this with a {@code ...Other} key for the second
 * party; this command has none.</p>
 *
 * <p>The self path is asserted too and must not change: a player toggling their own unlimited keeps the sentence they
 * read today. {@code Essence.TESTING} is cleared around the dispatches, because the TESTING override makes every
 * authorization fail.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class UnlimitedGiverIsNamedInTheReceiverMessageTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("unlimitedWorld");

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
    public void theReceiverIsToldWhoGrantedAndWhoTookTheGrantAway() {
        final PlayerMock giver = this.player("unlimitedGiver");
        this.grant(giver, "essence.unlimited");
        this.grant(giver, "essence.unlimited.others");
        final PlayerMock receiver = this.player("unlimitedReceiver");

        this.dispatch(giver, "unlimited stone unlimitedReceiver");
        final String granted = this.messages(receiver);
        assertTrue(granted.contains("unlimitedGiver gave you unlimited placing of stone"),
                "the player given unlimited stone by a staffer was not told who gave it to them: the command sends"
                        + " the giver's own sentence, which names no actor at all, so the receiver reads a"
                        + " third-person line about themselves and cannot tell who did it. Said: [" + granted + "]");

        this.dispatch(giver, "unlimited stone unlimitedReceiver");
        final String taken = this.messages(receiver);
        assertTrue(taken.contains("unlimitedGiver took away your unlimited placing of stone"),
                "the player whose unlimited stone a staffer took away was not told who took it: the same sentence is"
                        + " sent again with nobody named. Said: [" + taken + "]");
    }

    @Test
    public void theSelfPathSaysWhatItSaidBefore() {
        final PlayerMock player = this.player("unlimitedSelf");
        this.grant(player, "essence.unlimited");

        this.dispatch(player, "unlimited stone");
        final String said = this.messages(player);
        assertTrue(said.contains("Giving unlimited amount of stone to unlimitedSelf"),
                "a player toggling their own unlimited no longer reads the sentence this command has always sent"
                        + " them, so the fix for the receiver changed the path nobody complained about. Said: ["
                        + said + "]");
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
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

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }
}
