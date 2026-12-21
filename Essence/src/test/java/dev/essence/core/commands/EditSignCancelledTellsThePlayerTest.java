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
import dev.essence.core.TestTeardown;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.SignChangeEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins what {@code /editsign} tells the player when another plugin refuses the change.
 *
 * <p>{@code Commandeditsign#callSignEvent} answers {@code true} for a cancelled {@code SignChangeEvent}, and every
 * caller of it reads that {@code true} as "stop, the event refused this" and returns before its success line — so the
 * player who typed the command is told nothing at all. The player clicked a sign, typed the command, and the sign is
 * unchanged with no explanation: they blame the plugin that edits signs instead of the one that refused.
 *
 * <p>MockBukkit 4.76.1 implements no ray trace, so {@code getTargetBlockExact} throws "Not implemented"; the player here
 * overrides it to answer the sign the case placed, the same way {@code EditsignWaxedRefusalTest} reaches the waxed
 * branch. The sign is a mocked {@link Sign} state because that test's comment records why a real one cannot be placed.
 * The case proves the harness actually refused the edit before it says anything about the reply, so a fixture that
 * never reached the sign cannot be read as the defect.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EditSignCancelledTellsThePlayerTest {

    private static final String EDITSIGN_NODE = "essence.editsign";

    private Essence ess;
    private ServerMock server;
    private World world;
    private SignSide side;
    private RefusingSignChanges refusals;
    private VersionUtil.BukkitVersion realVersion;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("editSignCancelledWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.refusals = new RefusingSignChanges();
        this.server.getPluginManager().registerEvents(this.refusals, this.ess);
        this.realVersion = VersionUtil.getServerBukkitVersion();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        pinVersion(this.realVersion);
        Essence.TESTING = true;
        if (this.refusals != null) {
            HandlerList.unregisterAll(this.refusals);
        }
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aRefusedSignEditIsAnnouncedAndTheSignKeepsItsLine() {
        pinVersion(VersionUtil.BukkitVersion.fromString("1.21.8-R0.1-SNAPSHOT"));
        final SignAimingPlayer player = this.player("editSignCancelledOwner");
        this.refusals.refuse(player.getName());

        this.dispatch(player);

        assertTrue(this.refusals.sawAnEvent(), "the harness never received a SignChangeEvent, so this case cannot show"
                + " what a refused /editsign says - the command may never have found the sign in front of the player");
        verify(this.side, never()).setLine(anyInt(), anyString());
        final String said = ChatColor.stripColor(messages(player));
        assertFalse(said.contains(ChatColor.stripColor(I18n.tlLiteral("internalError"))),
                "the command threw instead of reaching its cancellation branch, so nothing was proved about what the"
                        + " player is told: [" + said + "]");
        assertTrue(said.contains("another plugin refused it"),
                "/editsign was refused by another plugin and the player was told nothing, so they see an unchanged sign"
                        + " and no reason for it: Commandeditsign#callSignEvent returns true on a cancelled"
                        + " SignChangeEvent and every caller returns before its success line without answering. The"
                        + " player was told: [" + said + "]");
    }

    private SignAimingPlayer player(final String name) {
        final SignAimingPlayer player = new SignAimingPlayer(this.server, name, this.sign());
        this.server.addPlayer(player);
        this.ess.getUser(player);
        player.addAttachment(this.ess, EDITSIGN_NODE, true);
        return player;
    }

    private void dispatch(final PlayerMock player) {
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(player, "editsign set 1 hello");
        } finally {
            Essence.TESTING = testing;
        }
    }

    /** A blank oak sign whose front face the player is standing on. */
    private Block sign() {
        final Block block = mock(Block.class);
        final Sign state = mock(Sign.class);
        final org.bukkit.block.data.type.Sign data = mock(org.bukkit.block.data.type.Sign.class);
        this.side = mock(SignSide.class);

        when(block.getType()).thenReturn(Material.OAK_SIGN);
        when(block.getState()).thenReturn(state);
        when(state.getType()).thenReturn(Material.OAK_SIGN);
        when(state.getBlock()).thenReturn(block);
        when(state.getLocation()).thenReturn(new Location(this.world, 0, 64, 0));
        when(state.getBlockData()).thenReturn(data);
        when(state.isWaxed()).thenReturn(false);
        when(state.getSide(any(Side.class))).thenReturn(this.side);
        when(data.getRotation()).thenReturn(BlockFace.NORTH);
        when(this.side.getLines()).thenReturn(new String[] {"", "", "", ""});
        when(this.side.getLine(0)).thenReturn("");
        return block;
    }

    private static String messages(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = player.nextMessage();
        }
        return said.toString();
    }

    private static void pinVersion(final VersionUtil.BukkitVersion version) {
        try {
            final Field field = VersionUtil.class.getDeclaredField("serverVersion");
            field.setAccessible(true);
            field.set(null, version);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("VersionUtil no longer caches the running server version in a serverVersion"
                    + " field, so a server version cannot be pinned for this case", ex);
        }
    }

    /** Refuses the named player's sign changes the way another plugin would, through the cancellable event. */
    private static final class RefusingSignChanges implements Listener {
        private final Set<String> refused = new HashSet<>();
        private int events;

        @EventHandler(priority = EventPriority.LOWEST)
        public void onSignChange(final SignChangeEvent event) {
            this.events++;
            if (event.getPlayer() != null && this.refused.contains(event.getPlayer().getName())) {
                event.setCancelled(true);
            }
        }

        private boolean sawAnEvent() {
            return this.events > 0;
        }

        private void refuse(final String playerName) {
            this.refused.add(playerName);
        }
    }

    /** A player whose ray trace reaches the sign the case placed. */
    private static final class SignAimingPlayer extends PlayerMock {
        private final Block target;

        private SignAimingPlayer(final ServerMock server, final String name, final Block target) {
            super(server, name);
            this.target = target;
        }

        @Override
        public Block getTargetBlockExact(final int maxDistance) {
            return this.target;
        }

        @Override
        public Block getTargetBlock(final Set<Material> transparent, final int maxDistance) {
            return this.target;
        }
    }
}
