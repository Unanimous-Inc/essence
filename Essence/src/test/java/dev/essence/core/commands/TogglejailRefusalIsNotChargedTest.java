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
 * Pins what {@code /togglejail} charges across a refusal and across a run that went ahead.
 *
 * <p>{@code EssenceCommand#run(Server, User, …)} charges on the way out of the command body, whatever the body did.
 * {@code Commandtogglejail#run} answers {@code mayNotJail} — the target holds {@code essence.jail.exempt} — and
 * returns, so the staffer pays the {@code /togglejail} price for a run in which nobody was jailed.</p>
 *
 * <p>The allowed half takes the price once: it only has to reach the end of the body, because the charge happens when
 * the body returns and the jail teleport completes later on its own future. The command cost is written into
 * {@code Settings}' own command-cost cache, the way {@code RepairChargeRefusalTest} does, and a guard asserts the
 * write took — without a price neither case could reach a charge at all.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TogglejailRefusalIsNotChargedTest {

    private static final double STARTING_BALANCE = 100.0;
    private static final double COST = 10.0;

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() throws Exception {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("togglejailChargeWorld");

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.ess.getJails().setJail("cell", new Location(this.world, 12.5, 64.0, 12.5));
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
    public void aRefusedJailLeavesTheBalanceAlone() throws Exception {
        final PlayerMock staffer = this.player("jailRefusedStaffer");
        this.grant(staffer, "essence.togglejail");
        final PlayerMock exempt = this.player("jailExemptTarget");
        this.grant(exempt, "essence.jail.exempt");
        final User stafferUser = this.ess.getUser(staffer);
        stafferUser.setMoney(BigDecimal.valueOf(STARTING_BALANCE));
        this.drain(staffer);

        this.dispatch(staffer, "togglejail " + exempt.getName());

        final String said = this.drain(staffer);
        assertTrue(said.contains("You may not jail that person"),
                "the staffer was not refused, so this case never reached the branch it describes: a target holding"
                        + " essence.jail.exempt must answer the refusal. Said: [" + said + "]");
        assertEquals(STARTING_BALANCE, stafferUser.getMoney().doubleValue(), 0.001,
                "/togglejail charged a staffer for a run it refused: the exempt branch answers its sentence and"
                        + " returns, and the dispatcher's tail charges whatever the body did. Balance read back as ["
                        + stafferUser.getMoney() + "]");
    }

    @Test
    public void aJailThatWentAheadIsChargedOnce() throws Exception {
        final PlayerMock staffer = this.player("jailChargedStaffer");
        this.grant(staffer, "essence.togglejail");
        final PlayerMock target = this.player("jailChargedTarget");
        final User stafferUser = this.ess.getUser(staffer);
        stafferUser.setMoney(BigDecimal.valueOf(STARTING_BALANCE));
        this.drain(staffer);

        this.dispatch(staffer, "togglejail " + target.getName());

        assertEquals(STARTING_BALANCE - COST, stafferUser.getMoney().doubleValue(), 0.001,
                "a /togglejail that reached the jail took no price, so the refusal assertion above could pass by"
                        + " charging nothing at all. Balance read back as [" + stafferUser.getMoney() + "]");
    }

    @Test
    public void theCommandCostIsConfiguredSoTheChargeCanHappen() {
        assertTrue(this.ess.getSettings().getCommandCost("togglejail").signum() > 0,
                "the harness could not write command-costs.togglejail, so no charge happens and the cases above would"
                        + " pass without reaching the branch they describe");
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
            costs.put("togglejail", BigDecimal.valueOf(COST));
            field.set(this.ess.getSettings(), costs);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its command-cost cache in a commandCosts field, so a"
                    + " command cost cannot be set for this test", ex);
        }
    }
}
