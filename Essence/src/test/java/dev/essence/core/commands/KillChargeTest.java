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
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /kill} costs over a selector: the price belongs to the run, not to each target.
 *
 * <p>The command gate charges after {@code run} returns, and a command that did nothing declines the price by throwing
 * {@code NoChargeException}. Once the selector loop answers a per-target refusal and carries on, a run whose every
 * target was exempt or protected reached the gate's charge with nothing killed, so a staffer paid for a death that
 * never happened. A run that killed one target and skipped another is the opposite error and must still pay once.</p>
 *
 * <p>Each case asserts that the selector reached its targets and that the exemption or the protection is the reason
 * they survived: a run that charged nothing because the selector matched nobody would satisfy a balance assertion
 * while proving nothing.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class KillChargeTest {

    private static final String SELECTOR = "killCharge";
    private static final BigDecimal PRICE = BigDecimal.TEN;
    private static final BigDecimal PURSE = BigDecimal.valueOf(100.0D);

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("killChargeWorld");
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

    @AfterEach
    public void resetState() throws Exception {
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
        this.clearCommandCost("kill");
    }

    @Test
    public void aRunThatKilledNobodyTakesNothing() throws Exception {
        final PlayerMock staffer = this.player("chargeStafferOne", "essence.kill");
        final PlayerMock first = this.exempt("killChargeExemptA");
        final PlayerMock second = this.exempt("killChargeExemptB");
        this.setCommandCost("kill", PRICE);
        final User stafferUser = this.ess.getUser(staffer);
        stafferUser.setMoney(PURSE);

        this.dispatch(staffer, "kill", SELECTOR);

        final String said = this.messages(staffer);
        assertTrue(said.contains(first.getName()) && said.contains(second.getName()),
                "the selector never reached the exempt targets, so a charge of nothing proves nothing: [" + said + "]");
        assertEquals(first.getMaxHealth(), first.getHealth(), 0.001D,
                "the fixture killed a player it had made exempt");
        assertEquals(second.getMaxHealth(), second.getHealth(), 0.001D,
                "the fixture killed a player it had made exempt");
        assertEquals(0, PURSE.compareTo(stafferUser.getMoney()),
                "the staffer paid " + PURSE.subtract(stafferUser.getMoney()) + " for a run in which every target was"
                        + " exempt: the balance is " + stafferUser.getMoney());
    }

    @Test
    public void aRunThatKilledOneTargetTakesThePriceOnce() throws Exception {
        final PlayerMock staffer = this.player("chargeStafferTwo", "essence.kill");
        final PlayerMock exempt = this.exempt("killChargeExemptC");
        final PlayerMock doomed = this.player("killChargeDoomed");
        this.setCommandCost("kill", PRICE);
        final User stafferUser = this.ess.getUser(staffer);
        stafferUser.setMoney(PURSE);

        this.dispatch(staffer, "kill", SELECTOR);

        final String said = this.messages(staffer);
        assertEquals(0.0D, doomed.getHealth(), 0.001D,
                "the selected target that was not exempt survived, so this case cannot say what the run cost: [" + said
                        + "]");
        assertEquals(exempt.getMaxHealth(), exempt.getHealth(), 0.001D,
                "the run killed the exempt target it was told to skip: [" + said + "]");
        assertEquals(0, PURSE.subtract(PRICE).compareTo(stafferUser.getMoney()),
                "the run killed one target and left " + stafferUser.getMoney() + " of " + PURSE + ", so it did not"
                        + " take exactly one price");
    }

    @Test
    public void aRunWhoseKillsWereAllCancelledTakesNothing() throws Exception {
        final PlayerMock staffer = this.player("chargeStafferThree", "essence.kill");
        final PlayerMock first = this.player("killChargeProtectedA");
        final PlayerMock second = this.player("killChargeProtectedB");
        this.server.getPluginManager().registerEvents(new Protection(first.getName(), second.getName()), this.ess);
        this.setCommandCost("kill", PRICE);
        final User stafferUser = this.ess.getUser(staffer);
        stafferUser.setMoney(PURSE);

        this.dispatch(staffer, "kill", SELECTOR);

        final String said = this.messages(staffer);
        assertTrue(said.contains(first.getName()) && said.contains(second.getName()),
                "the selector never reached both protected targets, so a charge of nothing proves nothing: [" + said
                        + "]");
        assertEquals(first.getMaxHealth(), first.getHealth(), 0.001D,
                "a protection that cancelled the damage still lost the player");
        assertFalse(said.contains("Killed"),
                "the run reported a kill it never made: [" + said + "]");
        assertEquals(0, PURSE.compareTo(stafferUser.getMoney()),
                "the staffer paid " + PURSE.subtract(stafferUser.getMoney()) + " for a run whose every kill a plugin"
                        + " cancelled: the balance is " + stafferUser.getMoney());
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        assertNotNull(this.ess.getUser(player), "the fixture could not create a user for " + name);
        return player;
    }

    private PlayerMock exempt(final String name) {
        final PlayerMock player = this.player(name);
        player.addAttachment(this.ess, "essence.kill.exempt", true);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            assertTrue(this.ess.getUser(player).isAuthorized("essence.kill.exempt"),
                    "the fixture could not grant " + name + " the exemption this case is about");
        } finally {
            Essence.TESTING = testing;
        }
        return player;
    }

    private void dispatch(final PlayerMock player, final String commandName, final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(commandName);
        assertNotNull(command, "plugin.yml no longer declares /" + commandName);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.ess.onCommand(player, command, commandName, args);
        } finally {
            Essence.TESTING = testing;
        }
    }

    private String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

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
                        + ", so this case cannot say what the run cost");
    }

    @SuppressWarnings("unchecked")
    private void clearCommandCost(final String command) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        final Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
        if (costs != null) {
            costs.remove(command);
        }
    }

    /**
     * Cancels the damage a command asks for, the way a protection plugin does.
     */
    public static final class Protection implements Listener {

        private final String first;
        private final String second;

        private Protection(final String first, final String second) {
            this.first = first;
            this.second = second;
        }

        /**
         * Cancels the kill for the two players this case protects.
         *
         * @param event the damage the command asked for
         */
        @EventHandler
        public void onDamage(final EntityDamageEvent event) {
            final String name = event.getEntity().getName();
            if (!name.equals(this.first) && !name.equals(this.second)) {
                return;
            }
            event.setCancelled(true);
        }
    }
}
