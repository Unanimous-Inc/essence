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

import dev.essence.api.v2.events.HomeModifyEvent;
import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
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
import dev.essence.core.config.EssenceConfiguration;

import java.io.File;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /sethome} charges when {@code confirm-home-overwrite} asks the player first.
 *
 * <p>{@code EssenceCommand#run(..., cmd, args)} charges after the command body returns, and an overwrite with
 * confirmation answers {@code homeConfirmation} and changes nothing. That invocation was charged anyway, so a player
 * who answered the confirmation and then set one home paid twice for one home. The confirmation delivers no state, so
 * it must not reach the charge; the real set is the invocation that pays.
 *
 * <p>A refused set is the second half of the same question: {@code Commandsethome} answers the refusal and returns, and
 * the charge used to land on a home that was never written. Nobody pays for something that did not happen.
 *
 * <p>Both numbers are pinned. Without the second, a fix could pass by charging nothing at all.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SetHomeConfirmChargesOnceTest {

    private static final double COST = 10.0;
    private static final double STARTING_BALANCE = 100.0;

    private ServerMock server;
    private Essence ess;
    private World world;
    private Commandsethome command;
    private RefusingHomeModifies refusals;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("sethomeChargeWorld");
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }
        this.command = new Commandsethome();
        this.command.setEssence(this.ess);
        this.refusals = new RefusingHomeModifies();
        this.server.getPluginManager().registerEvents(this.refusals, this.ess);
        setCommandCost();
        enableConfirmHomeOverwrite();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        if (this.refusals != null) {
            HandlerList.unregisterAll(this.refusals);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowTheCommandItsNodes() {
        Essence.TESTING = false;
        this.refusals.clear();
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
    public void oneConfirmationAndOneSetAreChargedOnce() throws Exception {
        final PlayerMock owner = this.player("sethomeChargeAgain");
        final User user = this.ess.getUser(owner);
        user.setMoney(BigDecimal.valueOf(STARTING_BALANCE));
        user.setHome("base", new Location(this.world, 1.5, 64.0, 1.5));
        this.drain(owner);

        this.runSethome(user);

        assertEquals(STARTING_BALANCE, user.getMoney().doubleValue(), 0.001,
                "the confirmation invocation was charged: it answered homeConfirmation and wrote no home, so the player"
                        + " paid for an invocation that delivers nothing and is then charged again for the set. Balance"
                        + " read back as [" + user.getMoney() + "]");

        this.runSethome(user);

        assertEquals(STARTING_BALANCE - COST, user.getMoney().doubleValue(), 0.001,
                "one answered confirmation and one real set cost the player twice for one home: the set is the"
                        + " invocation that delivers, so it pays once and the confirmation pays nothing. Balance read"
                        + " back as [" + user.getMoney() + "]");
    }

    @Test
    public void aRefusedSetIsNotCharged() throws Exception {
        final PlayerMock owner = this.player("sethomeChargeRefused");
        final User user = this.ess.getUser(owner);
        user.setMoney(BigDecimal.valueOf(STARTING_BALANCE));
        user.setHome("base", new Location(this.world, 1.5, 64.0, 1.5));
        this.refusals.refuse(owner.getName());
        this.drain(owner);

        this.runSethome(user);

        assertEquals(STARTING_BALANCE, user.getMoney().doubleValue(), 0.001,
                "a home another plugin refused was charged for: nothing was written, so nothing was delivered, and"
                        + " nobody pays for something that did not happen. Balance read back as [" + user.getMoney() + "]");
    }

    private PlayerMock player(final String name) {
        final PlayerMock player = this.server.addPlayer(name);
        player.setGameMode(GameMode.CREATIVE);
        player.setAllowFlight(true);
        player.teleport(new Location(this.world, 4.5, 64.0, 4.5));
        this.attachments.add(player.addAttachment(this.ess, "essence.sethome", true));
        return player;
    }

    private void runSethome(final User user) throws Exception {
        try {
            this.command.run(this.server, user, "sethome", null, new String[] {"base"});
        } catch (final NoChargeException endsTheCommand) {
            // The dispatcher swallows this; a direct run has to as well.
        }
    }

    private String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next.replaceAll("\u00a7.", "")).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    /** Command money costs are built once at load and cached in a private field. */
    private void setCommandCost() {
        try {
            final Field field = Settings.class.getDeclaredField("commandCosts");
            field.setAccessible(true);
            final Map<String, BigDecimal> costs = new HashMap<>();
            costs.put("sethome", BigDecimal.valueOf(COST));
            field.set(this.ess.getSettings(), costs);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its command-cost cache in a commandCosts field, so a"
                    + " command cost cannot be set for this test", ex);
        }
        assertTrue(this.ess.getSettings().getCommandCost("sethome").signum() > 0,
                "the harness could not write command-costs.sethome, so no charge happens and every balance assertion"
                        + " below would pass without testing anything");
    }

    /** The confirmation switch is read live from the config node, so the fixture writes that node. */
    private void enableConfirmHomeOverwrite() throws Exception {
        try {
            final Field field = Settings.class.getDeclaredField("config");
            field.setAccessible(true);
            final Object config = field.get(this.ess.getSettings());
            ((EssenceConfiguration) config).setProperty("confirm-home-overwrite", true);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer reads confirm-home-overwrite from its config node, so the"
                    + " confirmation invocation cannot be reached", ex);
        }
        assertTrue(this.ess.getSettings().isConfirmHomeOverwrite(),
                "the harness could not switch confirm-home-overwrite on, so the second case never sees a confirmation");
    }

    /** Refuses the named owner's home changes the way another plugin would, through the cancellable event. */
    private static final class RefusingHomeModifies implements Listener {
        private final Set<String> refused = new HashSet<>();

        @EventHandler(priority = EventPriority.LOWEST)
        public void onHomeModify(final HomeModifyEvent event) {
            if (event.getHomeOwner() != null && event.getHomeOwner().getBase() != null
                    && this.refused.contains(event.getHomeOwner().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }

        private void clear() {
            this.refused.clear();
        }
    }
}
