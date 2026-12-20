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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.BanList;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the moderation commands that charge a staffer for a refusal.
 *
 * <p>The command gate charges after {@code run} returns ({@code EssenceCommand#run(Server, User, String, Command,
 * String[])}), and these three answer a refusal and then return: {@code /sudo} on yourself, {@code /warn list} without
 * the node for it, and {@code /tempban} on a player who is exempt. In each case nothing happened and the staffer paid
 * the {@code command-costs} price for it.</p>
 *
 * <p>The node checks only answer when {@code Essence.TESTING} is clear, so the dispatch clears it and the fixture
 * grants exactly the nodes each command needs.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModerationChargeRefusalTest {

    private Essence ess;
    private ServerMock server;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("moderationWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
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

    /** A command price is global, so a case that prices one must drop it before the next case reads it. */
    @AfterEach
    public void clearPricedCommands() throws Exception {
        clearCommandCost("sudo");
        clearCommandCost("warn");
        clearCommandCost("tempban");
    }

    @Test
    public void sudoOnYourselfTakesNothing() throws Exception {
        final PlayerMock staffer = this.player("sudoStaffer", "essence.sudo");
        final User stafferUser = this.ess.getUser(staffer);
        setCommandCost("sudo", BigDecimal.TEN);
        stafferUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(staffer, "sudo sudoStaffer say hello");

        final String said = ChatColor.stripColor(messages(staffer));
        assertTrue(said.contains("cannot sudo yourself"),
                "/sudo never answered the self-refusal, so this case cannot say what it cost: [" + said + "]");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(stafferUser.getMoney()),
                "the staffer paid " + BigDecimal.valueOf(100.0D).subtract(stafferUser.getMoney()) + " for a /sudo that"
                        + " ran no command: the balance is " + stafferUser.getMoney());
    }

    @Test
    public void warnListWithoutItsNodeTakesNothing() throws Exception {
        this.player("warnTarget");
        final PlayerMock staffer = this.player("warnStaffer", "essence.warn");
        final User stafferUser = this.ess.getUser(staffer);
        setCommandCost("warn", BigDecimal.TEN);
        stafferUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(staffer, "warn list warnTarget");

        final String said = ChatColor.stripColor(messages(staffer));
        assertTrue(said.contains("You do not have permission"),
                "/warn list never answered the missing-node refusal, so this case cannot say what it cost: ["
                        + said + "]");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(stafferUser.getMoney()),
                "the staffer paid " + BigDecimal.valueOf(100.0D).subtract(stafferUser.getMoney()) + " for a /warn list"
                        + " they were refused: the balance is " + stafferUser.getMoney());
    }

    @Test
    public void tempbanOnAnExemptPlayerTakesNothing() throws Exception {
        final PlayerMock target = this.player("tempbanExemptTarget", "essence.tempban.exempt");
        final PlayerMock staffer = this.player("tempbanStaffer", "essence.tempban");
        final User stafferUser = this.ess.getUser(staffer);
        setCommandCost("tempban", BigDecimal.TEN);
        stafferUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(staffer, "tempban tempbanExemptTarget 1d griefing");

        final String said = ChatColor.stripColor(messages(staffer));
        assertTrue(said.contains("may not tempban that player"),
                "/tempban never answered the exempt refusal, so this case cannot say what it cost: [" + said + "]");
        assertFalse(this.ess.getServer().getBanList(BanList.Type.NAME).isBanned(target.getName()),
                "the exempt player was banned, so this case cannot say what the refusal cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(stafferUser.getMoney()),
                "the staffer paid " + BigDecimal.valueOf(100.0D).subtract(stafferUser.getMoney()) + " for a /tempban"
                        + " that banned nobody: the balance is " + stafferUser.getMoney());
    }

    @Test
    public void warnClearWithNothingToClearTakesNothing() throws Exception {
        final PlayerMock target = this.player("warnClearTarget");
        final PlayerMock staffer = this.player("warnClearStaffer", "essence.warn", "essence.warn.clear");
        final User stafferUser = this.ess.getUser(staffer);
        setCommandCost("warn", BigDecimal.TEN);
        stafferUser.setMoney(BigDecimal.valueOf(100.0D));

        assertEquals(0, this.ess.getWarnings().get(target.getName()).size(),
                "the target already carries warnings, so a clear would have something to do");

        this.dispatch(staffer, "warn clear warnClearTarget");

        final String said = ChatColor.stripColor(messages(staffer));
        assertTrue(said.contains("has no warnings"),
                "/warn clear never answered that it cleared nothing, so this case cannot say what it cost: ["
                        + said + "]");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(stafferUser.getMoney()),
                "the staffer paid " + BigDecimal.valueOf(100.0D).subtract(stafferUser.getMoney()) + " for a /warn clear"
                        + " that cleared nothing: the balance is " + stafferUser.getMoney());
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        return player;
    }

    private void dispatch(final PlayerMock player, final String line) {
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, line);
        } finally {
            Essence.TESTING = testing;
        }
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /**
     * Prices one command the way {@code command-costs} does at startup, and proves the gate reads that price - the
     * shipped config leaves the section empty, so the cache is null until a server prices something.
     */
    @SuppressWarnings("unchecked")
    private void setCommandCost(final String command, final BigDecimal cost) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
        if (costs == null) {
            costs = new HashMap<>();
            field.set(this.ess.getSettings(), costs);
        }
        costs.put(command, cost);
        assertEquals(0, cost.compareTo(this.ess.getSettings().getCommandCost(command)),
                "the gate reads " + this.ess.getSettings().getCommandCost(command) + " for " + command
                        + ", so this case cannot say what the refusal cost");
    }

    /** Drops the price a case set, so the next case reads the configuration the server shipped with. */
    @SuppressWarnings("unchecked")
    private void clearCommandCost(final String command) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        final Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
        if (costs != null) {
            costs.remove(command);
        }
    }
}
