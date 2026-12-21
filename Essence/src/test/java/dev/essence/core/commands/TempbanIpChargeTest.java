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
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.BanList;
import org.bukkit.ChatColor;
import org.bukkit.command.PluginCommand;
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
 * Pins that {@code /tempbanip} takes nothing for an address it refuses to ban.
 *
 * <p>The command answers {@code oversizedTempban} when the length is past {@code max-tempban-time} and returns, so the
 * command gate charged the {@code command-costs.tempbanip} price for a run that banned no address — the same branch
 * {@code /tempban} had, in the sibling command.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TempbanIpChargeTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("tempbanIpWorld");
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
        this.clearCommandCost("tempbanip");
        this.setMaxTempban(-1L);
    }

    @Test
    public void anAddressOverTheLimitIsRefusedAndTakesNothing() throws Exception {
        final PlayerMock staffer = this.player("tempbanIpStaffer", "essence.tempbanip");
        final User stafferUser = this.ess.getUser(staffer);
        this.setMaxTempban(1L);
        this.setCommandCost("tempbanip", BigDecimal.TEN);
        stafferUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(staffer, "tempbanip", "203.0.113.7", "30d", "griefing");

        final String said = messages(staffer);
        assertTrue(said.contains("You may not ban a player for this period of time"),
                "the oversized address was not refused, so this case cannot say what the refusal cost: [" + said + "]");
        assertFalse(this.ess.getServer().getBanList(BanList.Type.IP).isBanned("203.0.113.7"),
                "the address was banned past the configured limit, so this case cannot say what the refusal cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(stafferUser.getMoney()),
                "the staffer paid " + BigDecimal.valueOf(100.0D).subtract(stafferUser.getMoney()) + " for a /tempbanip"
                        + " that banned no address: the balance is " + stafferUser.getMoney());
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
        this.ess.getUser(player);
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

    /** {@code Settings} reads {@code max-tempban-time} from its live configuration, so the property is the value. */
    private void setMaxTempban(final long days) throws Exception {
        final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
        field.setAccessible(true);
        final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
        config.setProperty("max-tempban-time", days);
        assertEquals(days, this.ess.getSettings().getMaxTempban(),
                "the settings read " + this.ess.getSettings().getMaxTempban() + " for max-tempban-time, so this case"
                        + " cannot say what the refusal cost");
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(ChatColor.stripColor(next)).append('\n');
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
                        + ", so this case cannot say what the refusal cost");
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
}
