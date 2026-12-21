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
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /pweather} charges across a refusal and across a run that happened.
 *
 * <p>{@code Commandpweather#run} answers a sender without {@code essence.pweather.others} who names another player with
 * {@code pWeatherOthersPermission} and returns — and {@code EssenceCommand#run} charges on the way out of the command
 * body, whatever the body did. So the player reads a refusal and pays for the run anyway. The permission refusal is
 * the ending this case is about; the allowed run is here to prove the price is still taken, once, when something did
 * happen.</p>
 *
 * <p>The command cost is written into {@code Settings}' own command-cost cache, the way {@code RepairChargeRefusalTest}
 * does, and a guard asserts the write took: without a price neither case could reach a charge at all.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class PweatherRefusalIsNotChargedTest {

    private static final double STARTING_BALANCE = 100.0;
    private static final double COST = 10.0;

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("pweatherChargeWorld");

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.setCommandCost();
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
    public void aRefusedPweatherLeavesTheBalanceAlone() throws Exception {
        final PlayerMock player = this.player("pweatherRefused");
        this.grant(player, "essence.pweather");
        final PlayerMock other = this.player("pweatherOther");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.valueOf(STARTING_BALANCE));
        this.drain(player);

        this.dispatch(player, "pweather storm " + other.getName());

        final String said = this.drain(player);
        assertTrue(said.contains("You are not authorized to set other players' weather"),
                "the sender was not refused, so this case never reached the branch it describes: without"
                        + " essence.pweather.others, /pweather day <player> must answer the refusal. Said: [" + said + "]");
        assertEquals(STARTING_BALANCE, user.getMoney().doubleValue(), 0.001,
                "/pweather charged a player for a run it refused: the permission branch answers its sentence and returns,"
                        + " and the dispatcher's tail charges whatever the body did. Balance read back as ["
                        + user.getMoney() + "]");
    }

    @Test
    public void aRunThatHappenedIsChargedOnce() throws Exception {
        final PlayerMock player = this.player("pweatherCharged");
        this.grant(player, "essence.pweather");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.valueOf(STARTING_BALANCE));
        this.drain(player);

        this.dispatch(player, "pweather storm");

        final String said = this.drain(player);
        assertTrue(said.contains("Player weather is set to"),
                "the sender's own /pweather day did not set their time, so this case cannot show what a run that happened"
                        + " costs. Said: [" + said + "]");
        assertEquals(STARTING_BALANCE - COST, user.getMoney().doubleValue(), 0.001,
                "an answered /pweather did not take the one price for the one run, so the refusal assertion above could"
                        + " pass by charging nothing at all. Balance read back as [" + user.getMoney() + "]");
    }

    @Test
    public void theCommandCostIsConfiguredSoTheChargeCanHappen() {
        assertTrue(this.ess.getSettings().getCommandCost("pweather").signum() > 0,
                "the harness could not write command-costs.pweather, so no charge happens and the case above would pass"
                        + " without reaching the branch it describes");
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

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    private void setCommandCost() {
        try {
            final Field field = Settings.class.getDeclaredField("commandCosts");
            field.setAccessible(true);
            final Map<String, BigDecimal> costs = new HashMap<>();
            costs.put("pweather", BigDecimal.valueOf(COST));
            field.set(this.ess.getSettings(), costs);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its command-cost cache in a commandCosts field, so a"
                    + " command cost cannot be set for this test", ex);
        }
    }
}
