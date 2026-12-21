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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /gamemode} takes nothing for a change it refuses to make.
 *
 * <p>The refusal is reached from three doors and each one answers and then returns: the sender naming their own mode,
 * the sender naming somebody else, and a direct alias such as {@code /gmc} naming somebody else. The gate charges the
 * {@code command-costs.gamemode} price for a run in which no mode changed.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class GamemodeChargeTest {

    private Essence ess;
    private ServerMock server;
    private final List<PlayerMock> created = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.server.addSimpleWorld("gamemodeChargeWorld");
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
        this.clearCommandCost("gamemode");
    }

    @Test
    public void aModeTheSenderMayNotUseIsRefusedAndTakesNothing() throws Exception {
        final PlayerMock sender = this.player("gmSelf", "essence.gamemode");
        final User senderUser = this.ess.getUser(sender);
        this.setCommandCost("gamemode", BigDecimal.TEN);
        senderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(sender, "gamemode", "gamemode", "creative");

        final String said = messages(sender);
        assertTrue(said.contains("You do not have permission to change to gamemode"),
                "the mode the sender may not use was not refused, so this case cannot say what the refusal cost: ["
                        + said + "]");
        assertEquals(GameMode.SURVIVAL, sender.getGameMode(),
                "the sender was switched to a mode they may not use, so this case cannot say what the refusal cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(senderUser.getMoney()),
                "the sender paid " + BigDecimal.valueOf(100.0D).subtract(senderUser.getMoney()) + " for a /gamemode"
                        + " creative they were refused: the balance is " + senderUser.getMoney());
    }

    @Test
    public void aModeRefusedForAnotherPlayerTakesNothing() throws Exception {
        final PlayerMock sender = this.player("gmOther", "essence.gamemode", "essence.gamemode.others");
        final PlayerMock target = this.player("gmNamed");
        final User senderUser = this.ess.getUser(sender);
        this.setCommandCost("gamemode", BigDecimal.TEN);
        senderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(sender, "gamemode", "gamemode", "creative", "gmNamed");

        final String said = messages(sender);
        assertTrue(said.contains("You do not have permission to change to gamemode"),
                "the mode the sender may not hand out was not refused, so this case cannot say what the refusal cost: ["
                        + said + "]");
        assertEquals(GameMode.SURVIVAL, target.getGameMode(),
                "the named player was switched to a mode the sender may not hand out, so this case cannot say what the"
                        + " refusal cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(senderUser.getMoney()),
                "the sender paid " + BigDecimal.valueOf(100.0D).subtract(senderUser.getMoney()) + " for a /gamemode"
                        + " creative gmNamed they were refused: the balance is " + senderUser.getMoney());
    }

    @Test
    public void aDirectAliasRefusedForAnotherPlayerTakesNothing() throws Exception {
        final PlayerMock sender = this.player("gmAlias", "essence.gamemode", "essence.gamemode.others");
        final PlayerMock target = this.player("gmLancer");
        final User senderUser = this.ess.getUser(sender);
        this.setCommandCost("gamemode", BigDecimal.TEN);
        senderUser.setMoney(BigDecimal.valueOf(100.0D));

        this.dispatch(sender, "gamemode", "gmc", "gmLancer");

        final String said = messages(sender);
        assertTrue(said.contains("You do not have permission to change to gamemode"),
                "the alias did not refuse the mode, so this case cannot say what the refusal cost: [" + said + "]");
        assertEquals(GameMode.SURVIVAL, target.getGameMode(),
                "the alias switched the named player to a mode the sender may not hand out, so this case cannot say"
                        + " what the refusal cost");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(senderUser.getMoney()),
                "the sender paid " + BigDecimal.valueOf(100.0D).subtract(senderUser.getMoney()) + " for a /gmc"
                        + " gmLancer they were refused: the balance is " + senderUser.getMoney());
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

    private void dispatch(final PlayerMock player, final String commandName, final String label, final String... args)
            throws Exception {
        final PluginCommand command = this.server.getPluginCommand(commandName);
        assertNotNull(command, "plugin.yml no longer declares /" + commandName);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.ess.onCommand(player, command, label, args);
        } finally {
            Essence.TESTING = testing;
        }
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
