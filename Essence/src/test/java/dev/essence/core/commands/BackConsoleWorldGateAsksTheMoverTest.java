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

import dev.essence.core.CommandSource;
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
 * Pins that the cross-world gate of {@code /back <player>} is asked of the player who would move, not of the player
 * who typed the command.
 *
 * <p>{@code teleportBack} runs both checks inside {@code if (sender.isPlayer())}, so a console {@code /back <player>}
 * skipped the mover's {@code essence.worlds.<destination>} node and sent them into a world they have no access to.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BackConsoleWorldGateAsksTheMoverTest {

    private Essence ess;
    private ServerMock server;
    private World here;
    private World elsewhere;
    private Commandback command;
    private final List<PlayerMock> created = new ArrayList<>();
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.here = this.server.addSimpleWorld("backGateHere");
        this.elsewhere = this.server.addSimpleWorld("backGateElsewhere");
        ((Settings) this.ess.getSettings()).getConfig().setProperty("world-teleport-permissions", true);
        this.command = new Commandback();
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
    public void aConsoleBackDoesNotMoveAPlayerWithoutTheDestinationNode() throws Exception {
        final PlayerMock target = this.online("backGateTarget", this.here);
        final User targetUser = this.ess.getUser(target);
        targetUser.setLastLocation(new Location(this.elsewhere, 0.5, 64.0, 0.5));

        try {
            this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "back",
                    new String[] {target.getName()});
            fail("the console ran /back <player> and the command neither refused the world the mover has no node for"
                    + " nor reported a charge - it ended without an answer");
        } catch (final TranslatableException thrown) {
            assertEquals(this.expected("noPerm", "essence.worlds." + this.elsewhere.getName()), plain(thrown.getMessage()),
                    "the console ran /back <player> and the player was refused for a reason other than the missing"
                            + " destination node");
        } catch (final NoChargeException thrown) {
            fail("the console ran /back <player> and a player in another world with no node for the destination was"
                    + " sent on the teleport into it anyway");
        }
    }

    @Test
    public void aConsoleBackStillMovesAPlayerWithTheDestinationNode() throws Exception {
        final PlayerMock target = this.online("backGateAllowedTarget", this.here);
        final User targetUser = this.ess.getUser(target);
        this.attachments.add(target.addAttachment(this.ess, "essence.worlds." + this.elsewhere.getName(), true));
        targetUser.setLastLocation(new Location(this.elsewhere, 0.5, 64.0, 0.5));

        try {
            this.command.run(this.server, new CommandSource(this.ess, this.server.getConsoleSender()), "back",
                    new String[] {target.getName()});
        } catch (final TranslatableException thrown) {
            fail("the console ran /back <player> for a player holding the destination node and the move was refused: "
                    + plain(thrown.getMessage()));
        } catch (final NoChargeException ignored) {
            // the command's normal exit once the teleport has been handed off
        }
    }

    private PlayerMock online(final String name, final World world) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(new Location(world, 0.5, 64.0, 0.5));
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
