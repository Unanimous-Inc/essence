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
import io.papermc.lib.PaperLib;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that a bed spawn lookup that fails exceptionally still answers the sender.
 *
 * <p>{@code Commandhome} chains {@code PaperLib.getBedSpawnLocationAsync(player, true)} with a bare
 * {@code thenAccept} in both the {@code /home bed} branch and the no-argument list branch. A future that
 * completes exceptionally never reaches the {@code thenAccept}, so the player heard nothing at all: the list
 * never arrived and the bed request was silently dropped.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class HomeBedLookupFailureTest {

    private Essence ess;
    private ServerMock server;
    private World world;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("homeLookupWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.world = this.server.getWorld("homeLookupWorld");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        try {
            TestTeardown.settleAsyncWork(this.server);
        } finally {
            MockBukkit.unmock();
            Essence.TESTING = false;
        }
    }

    @AfterEach
    public void resetPlayers() {
        Essence.TESTING = true;
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aFailedBedLookupDoesNotSwallowTheHomeList() throws Exception {
        final PlayerMock player = this.player("homeListVictim", false);
        final User user = this.ess.getUser(player);
        user.setHome("base", new Location(this.world, 0.5, 64.0, 0.5));
        user.setHome("farm", new Location(this.world, 1.5, 64.0, 1.5));
        this.drain(player);

        this.withFailingBedLookup(() -> this.dispatch(player, "home"));

        final String said = this.messages(player);
        assertTrue(said.contains("base") && said.contains("farm"),
                "the bed lookup failed and the home list never reached the player, so /home answered nothing: ["
                        + said + "]");
    }

    @Test
    public void aFailedBedLookupAnswersTheBedRequest() throws Exception {
        final PlayerMock player = this.player("homeBedVictim", true);
        this.drain(player);

        this.withFailingBedLookup(() -> this.dispatch(player, "home", "bed"));

        final String said = this.messages(player);
        assertTrue(said.contains("bed lookup refused"),
                "the bed lookup failed and /home bed told the player nothing about it: [" + said + "]");
    }

    private PlayerMock player(final String name, final boolean bedNode) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(this.world, 0.5, 64.0, 0.5));
        player.addAttachment(this.ess, "essence.home", true);
        if (bedNode) {
            player.addAttachment(this.ess, "essence.home.bed", true);
        }
        this.created.add(player);
        return player;
    }

    private void withFailingBedLookup(final ThrowingRunnable run) throws Exception {
        final CompletableFuture<Location> failed = new CompletableFuture<>();
        failed.completeExceptionally(new IllegalStateException("bed lookup refused"));
        try (final MockedStatic<PaperLib> paperlib = Mockito.mockStatic(PaperLib.class, Mockito.CALLS_REAL_METHODS)) {
            paperlib.when(() -> PaperLib.getBedSpawnLocationAsync(Mockito.any(Player.class), Mockito.anyBoolean()))
                    .thenReturn(failed);
            run.run();
        }
    }

    private void dispatch(final PlayerMock player, final String commandName, final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(commandName);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.ess.onCommand(player, command, commandName, args);
        } finally {
            Essence.TESTING = testing;
        }
    }

    private void drain(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard anything the join flow queued before the command under test
        }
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

    private interface ThrowingRunnable {
        void run() throws Exception;
    }
}
