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
import dev.essence.core.ProviderFactory;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.legacy.provider.DamageEventProvider;
import dev.essence.legacy.provider.Provider;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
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

        this.installDamageProvider();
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
        assertEquals(0, PURSE.compareTo(stafferUser.getMoney()),
                "the staffer paid " + PURSE.subtract(stafferUser.getMoney()) + " for a run in which every target was"
                        + " exempt: the balance is " + stafferUser.getMoney());
    }

    @Test
    public void oneKillTakesThePriceOnce() throws Exception {
        final PlayerMock staffer = this.player("chargeStafferTwo", "essence.kill");
        final PlayerMock doomed = this.player("killChargeDoomed");
        this.setCommandCost("kill", PRICE);
        final User stafferUser = this.ess.getUser(staffer);
        stafferUser.setMoney(PURSE);

        this.dispatch(staffer, "kill", doomed.getName());

        final String said = this.messages(staffer);
        assertTrue(said.contains(doomed.getName()),
                "the kill was never reported, so this case cannot say what it cost: [" + said + "]");
        assertEquals(0, PURSE.subtract(PRICE).compareTo(stafferUser.getMoney()),
                "the run killed one target and left " + stafferUser.getMoney() + " of " + PURSE + ", so it did not"
                        + " take exactly one price");
    }

    @Test
    public void aKillBesideASkippedTargetTakesThePriceOnce() throws Exception {
        final PlayerMock staffer = this.player("chargeStafferThree", "essence.kill");
        final PlayerMock exempt = this.exempt("killChargeExemptC");
        final PlayerMock doomed = this.player("killChargeDoomedToo");
        this.setCommandCost("kill", PRICE);
        final User stafferUser = this.ess.getUser(staffer);
        stafferUser.setMoney(PURSE);

        this.dispatch(staffer, "kill", SELECTOR);

        final String said = this.messages(staffer);
        assertTrue(said.contains(exempt.getName()) && said.contains(doomed.getName()),
                "the selector did not reach both targets, so the balance below proves nothing: [" + said + "]");
        assertEquals(0, PURSE.subtract(PRICE).compareTo(stafferUser.getMoney()),
                "a run that killed one target beside a skipped one left " + stafferUser.getMoney() + " of " + PURSE
                        + ", so it did not take exactly one price: [" + said + "]");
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
     * Selects a damage provider that fires the event the platform's own provider fires.
     *
     * <p>{@code Essence.TESTING} skips {@code ProviderFactory#finalizeRegistration()}, so {@code ess.provider} answers
     * null for every type and {@code /kill} fails on the provider before reaching the case. The provider installed here
     * fires a real {@link EntityDamageEvent}, so {@code /kill} can actually kill a MockBukkit player.</p>
     */
    @SuppressWarnings("unchecked")
    private void installDamageProvider() {
        try {
            final Field field = ProviderFactory.class.getDeclaredField("providers");
            field.setAccessible(true);
            final Map<Class<? extends Provider>, Provider> providers =
                    (Map<Class<? extends Provider>, Provider>) field.get(this.ess.getProviders());
            providers.put(DamageEventProvider.class, new EventFiringDamageProvider());
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("ProviderFactory no longer holds its selected providers in a providers field, "
                    + "so /kill cannot be exercised under MockBukkit", ex);
        }
    }

    /**
     * The damage event the platform's own provider fires, without the platform-specific constructor.
     */
    public static final class EventFiringDamageProvider implements DamageEventProvider {

        @Override
        public EntityDamageEvent callDamageEvent(final Player player, final EntityDamageEvent.DamageCause cause,
                                                 final double damage) {
            final EntityDamageEvent event = new EntityDamageEvent(player, cause, damage);
            player.getServer().getPluginManager().callEvent(event);
            return event;
        }
    }
}
