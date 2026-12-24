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
import dev.essence.core.I18n;
import dev.essence.core.Settings;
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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins that {@code /world tp <player> <world>} asks the mover's {@code essence.worlds.<world>} node, not the node of
 * the operator who typed the command.
 *
 * <p>{@code Commandworld#teleport} calls {@code requireWorldAccess(sender, world)}, so an operator holding the node
 * moved a player who holds none into that world, and an operator without it was refused a move the traveller was
 * allowed to make.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WorldTpWorldGateAsksTheMoverTest {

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
        this.sourceWorld = this.server.addSimpleWorld("worldTpGateSource");
        this.destinationWorld = this.server.addSimpleWorld("worldTpGateDestination");
        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        this.command = new Commandworld();
        this.command.setEssence(this.ess);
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
    public void anOperatorNodeDoesNotMoveAPlayerWithoutTheDestinationNode() throws Exception {
        final PlayerMock target = this.online("worldTpGateTarget", this.sourceWorld);
        final PlayerMock operator = this.online("worldTpGateOperator", this.sourceWorld);
        this.attachments.add(operator.addAttachment(this.ess, "essence.world.others", true));
        this.attachments.add(operator.addAttachment(this.ess, "essence.worlds." + this.destinationWorld.getName(), true));
        final User operatorUser = this.ess.getUser(operator);

        try {
            this.command.run(this.server, operatorUser, "world",
                    new String[] {"tp", target.getName(), this.destinationWorld.getName()});
            fail("the operator ran /world tp <player> <world> and a player in another world with no node for the"
                    + " destination was sent into it anyway");
        } catch (final TranslatableException thrown) {
            assertEquals(this.expected("noPerm", "essence.worlds." + this.destinationWorld.getName()),
                    plain(thrown.getMessage()),
                    "the player was refused for a reason other than the missing destination node");
        }
    }

    @Test
    public void aMoverNodeIsEnoughWithoutTheOperatorsGrant() throws Exception {
        final PlayerMock target = this.online("worldTpGateAllowedTarget", this.sourceWorld);
        final PlayerMock operator = this.online("worldTpGateAllowedOperator", this.sourceWorld);
        this.attachments.add(operator.addAttachment(this.ess, "essence.world.others", true));
        this.attachments.add(target.addAttachment(this.ess, "essence.worlds." + this.destinationWorld.getName(), true));
        final User operatorUser = this.ess.getUser(operator);

        try {
            this.command.run(this.server, operatorUser, "world",
                    new String[] {"tp", target.getName(), this.destinationWorld.getName()});
        } catch (final TranslatableException thrown) {
            fail("the player held essence.worlds." + this.destinationWorld.getName()
                    + " and was refused because the operator who typed the command did not: "
                    + plain(thrown.getMessage()));
        }
    }

    private PlayerMock online(final String name, final World world) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(world, 12.5, 64.0, 12.5));
        this.created.add(player);
        return player;
    }

    /** The wording an admin reads for a translation key, rendered the way a sender renders it. */
    private String expected(final String key, final Object... args) {
        return plain(this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args)));
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }
}
