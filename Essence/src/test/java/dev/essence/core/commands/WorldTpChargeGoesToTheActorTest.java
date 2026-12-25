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
import dev.essence.legacy.api.TranslatableException;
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

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins who pays for {@code /world tp <player> <world>}.
 *
 * <p>The command handed {@code new Trade("world", ess)} to the moved player's own {@code AsyncTeleport}, whose
 * affordability check and charge run against that player: an operator-requested move was paid for by the traveller,
 * where every sibling third-party move ({@code /warp <name> <player>}, {@code /spawn <player>}, {@code /back
 * <player>}) charges the actor and leaves a console move free.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldTpChargeGoesToTheActorTest {

    private static final BigDecimal PRICE = new BigDecimal("25");

    private Essence ess;
    private ServerMock server;
    private World sourceWorld;
    private World destinationWorld;
    private Commandworld command;
    private final List<PlayerMock> created = new ArrayList<>();
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.sourceWorld = this.server.addSimpleWorld("worldTpChargeSource");
        this.destinationWorld = this.server.addSimpleWorld("worldTpChargeDest");
        this.command = new Commandworld();
        this.command.setEssence(this.ess);
        this.priceWorldTeleport();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void allowRealPermissions() {
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void aBrokeMoverIsNotChargedForTheOperatorsRequest() throws Exception {
        final PlayerMock target = this.online("worldTpChargeTarget", new BigDecimal("0"));
        final PlayerMock operator = this.online("worldTpChargeRichOperator", new BigDecimal("100"));
        this.permits(operator);
        this.permits(target);
        this.drain(operator);
        this.drain(target);

        try {
            this.command.run(this.server, this.ess.getUser(operator), "world",
                    new String[] {"tp", target.getName(), this.destinationWorld.getName()});
        } catch (final NoChargeException ignored) {
            // the command's normal exit
        } catch (final RuntimeException refused) {
            // a throw that is not the charge refusal is the mock teleport, not the thing under test
        }

        final String operatorHeard = this.drain(operator);
        assertFalse(operatorHeard.contains("sufficient funds"),
                "the operator ran /world tp <player> <world> with the money for it, and the move was refused because"
                        + " the player they moved had none: [" + operatorHeard + "]");
    }

    @Test
    public void aBrokeOperatorIsRefusedEvenWhenTheMoverCanPay() throws Exception {
        final PlayerMock target = this.online("worldTpChargeRichTarget", new BigDecimal("100"));
        final PlayerMock operator = this.online("worldTpChargeBrokeOperator", new BigDecimal("0"));
        this.permits(operator);
        this.permits(target);
        this.drain(operator);
        this.drain(target);

        try {
            this.command.run(this.server, this.ess.getUser(operator), "world",
                    new String[] {"tp", target.getName(), this.destinationWorld.getName()});
        } catch (final NoChargeException ignored) {
            // the command's normal exit
        } catch (final TranslatableException refused) {
            // a refusal thrown out of the command answers the operator as well
        }

        final String operatorHeard = this.drain(operator);
        assertTrue(operatorHeard.contains("sufficient funds"),
                "the operator ran /world tp <player> <world> with no money at all and the move was allowed because"
                        + " the player they moved could pay: [" + operatorHeard + "]");
    }

    private void priceWorldTeleport() {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("commandCosts");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
            if (costs == null) {
                costs = new HashMap<>();
                field.set(this.ess.getSettings(), costs);
            }
            costs.put("world", PRICE);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its command costs in a 'commandCosts' map", ex);
        }
    }

    private void permits(final PlayerMock player) {
        this.attachments.add(player.addAttachment(this.ess, "essence.world.others", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.worlds." + this.destinationWorld.getName(), true));
    }

    private PlayerMock online(final String name, final BigDecimal money) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(this.sourceWorld, 12.5, 64.0, 12.5));
        final User user = this.ess.getUser(player);
        user.setMoney(money);
        this.created.add(player);
        return player;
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
}
