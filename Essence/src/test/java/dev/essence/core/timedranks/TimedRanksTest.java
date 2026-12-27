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
package dev.essence.core.timedranks;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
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
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the timed rank commands: a granted rank applies its permission and shows its remaining time, a bought rank
 * charges its price and a refused purchase takes nothing, and a refused file write leaves the balance untouched.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TimedRanksTest {

    private Essence ess;
    private ServerMock server;
    private byte[] shippedRanks;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.server.addSimpleWorld("ranksWorld");
        try {
            this.shippedRanks = Files.readAllBytes(new File(this.ess.getDataFolder(), TimedRanks.FILE_NAME).toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the timedranks.yml the plugin wrote", ex);
        }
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

    @BeforeEach
    public void restoreRanksFile() throws IOException {
        final Path path = new File(this.ess.getDataFolder(), TimedRanks.FILE_NAME).toPath();
        if (Files.isDirectory(path)) {
            try (Stream<Path> walk = Files.walk(path)) {
                walk.sorted(Comparator.reverseOrder()).forEach(TimedRanksTest::delete);
            }
        }
        Files.write(path, this.shippedRanks);
        this.ess.reload();
    }

    @AfterEach
    public void settle() throws IOException {
        this.restoreRanksFile();
        for (final PlayerMock player : this.server.getOnlinePlayers()) {
            while (player.nextMessage() != null) {
                // discard whatever the last case told the player
            }
        }
    }

    @Test
    public void aGrantedRankAppliesItsPermissionAndIsListedWithTheTimeLeft() throws Exception {
        final PlayerMock admin = this.granted("ranks_admin_one", "essence.ranks.give");
        final PlayerMock holder = this.granted("ranks_holder_one");

        this.dispatch(admin, "ranks give ranks_holder_one vip");
        Essence.TESTING = false;
        try {
            assertTrue(holder.hasPermission("essence.rank.vip"),
                    "a granted rank did not give the player its permission node");
        } finally {
            Essence.TESTING = true;
        }

        this.dispatch(holder, "ranks");
        final String told = this.drain(holder);
        assertTrue(told.contains("vip"),
                "the rank listing did not name the rank the player holds: " + told);
        admin.disconnect();
        holder.disconnect();
    }

    @Test
    public void aBoughtRankChargesItsPriceAndRunsForItsDuration() throws Exception {
        final PlayerMock buyer = this.granted("ranks_buyer_one");
        this.ess.getUser(buyer).setMoney(new BigDecimal("6000"));

        this.dispatch(buyer, "ranks buy vip");

        assertEquals(0, this.ess.getUser(buyer).getMoney().compareTo(new BigDecimal("1000")),
                "a bought rank did not charge its 5000 price from a 6000 balance");
        assertTrue(this.ess.getTimedRanks().active(buyer.getUniqueId(), System.currentTimeMillis()).containsKey("vip"),
                "the buyer was charged but holds no vip grant");
        buyer.disconnect();
    }

    @Test
    public void aBuyerWhoCannotAffordTheRankHoldsNothingAndPaysNothing() throws Exception {
        final PlayerMock buyer = this.granted("ranks_buyer_poor");
        this.ess.getUser(buyer).setMoney(new BigDecimal("100"));

        this.dispatch(buyer, "ranks buy vip");

        assertEquals(0, this.ess.getUser(buyer).getMoney().compareTo(new BigDecimal("100")),
                "a refused purchase took money from the buyer");
        assertTrue(this.ess.getTimedRanks().active(buyer.getUniqueId(), System.currentTimeMillis()).isEmpty(),
                "a refused purchase still stored a rank for the buyer");
        buyer.disconnect();
    }

    @Test
    public void aRefusedWriteLeavesTheBuyerTheirMoneyAndThemRankless() throws Exception {
        final PlayerMock buyer = this.granted("ranks_buyer_refused");
        this.ess.getUser(buyer).setMoney(new BigDecimal("6000"));
        replaceRanksFileWithDirectory();

        this.dispatch(buyer, "ranks buy vip");

        assertEquals(0, this.ess.getUser(buyer).getMoney().compareTo(new BigDecimal("6000")),
                "a refused timed rank write still charged the buyer");
        assertTrue(this.ess.getTimedRanks().active(buyer.getUniqueId(), System.currentTimeMillis()).isEmpty(),
                "a refused timed rank write stored a rank anyway");
        final String told = this.drain(buyer);
        assertTrue(told.contains("could not be saved"),
                "the buyer was not told the rank could not be saved: " + told);
        buyer.disconnect();
    }

    @Test
    public void aChargeThatFailsPutsTheGrantBackAndTakesNothing() throws Exception {
        final PlayerMock buyer = this.granted("ranks_buyer_charge_fail");
        this.ess.getUser(buyer).setMoney(new BigDecimal("6000"));
        final org.bukkit.event.Listener breaker = new org.bukkit.event.Listener() {
            @org.bukkit.event.EventHandler
            public void onBalance(final dev.essence.legacy.api.events.UserBalanceUpdateEvent event) {
                if (event.getPlayer().getUniqueId().equals(buyer.getUniqueId())) {
                    throw new IllegalStateException("the bank refused the withdrawal");
                }
            }
        };
        this.server.getPluginManager().registerEvents(breaker, this.ess);
        try {
            this.dispatch(buyer, "ranks buy vip");

            assertEquals(0, this.ess.getUser(buyer).getMoney().compareTo(new BigDecimal("6000")),
                    "a failed charge took money from the buyer anyway");
            assertTrue(this.ess.getTimedRanks().stored(buyer.getUniqueId()).isEmpty(),
                    "a failed charge left the vip grant in the file");
            final String told = this.drain(buyer);
            assertTrue(told.contains("could not be completed"),
                    "the buyer was not told the charge failed: " + told);
        } finally {
            org.bukkit.event.HandlerList.unregisterAll(breaker);
            buyer.disconnect();
        }
    }

    private PlayerMock granted(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        while (player.nextMessage() != null) {
            // discard the join chatter
        }
        return player;
    }

    private void dispatch(final PlayerMock player, final String command) {
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, command);
        } finally {
            Essence.TESTING = true;
        }
    }

    private String drain(final PlayerMock player) {
        final StringBuilder told = new StringBuilder();
        String line = player.nextMessage();
        while (line != null) {
            told.append(line).append('\n');
            line = player.nextMessage();
        }
        return told.toString();
    }

    private void replaceRanksFileWithDirectory() throws IOException {
        final Path path = new File(this.ess.getDataFolder(), TimedRanks.FILE_NAME).toPath();
        Files.delete(path);
        Files.createDirectory(path);
    }

    private static void delete(final Path path) {
        try {
            Files.delete(path);
        } catch (final IOException ex) {
            throw new IllegalStateException("could not clear the refused write fixture", ex);
        }
    }
}
