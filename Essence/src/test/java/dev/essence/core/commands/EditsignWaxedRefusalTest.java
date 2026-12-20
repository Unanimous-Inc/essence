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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.Locale;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pins what {@code /editsign} tells a player who may edit signs but may not edit a <em>waxed</em> one.
 *
 * <p>{@code essence.editsign.waxed.exempt} is the node {@code plugin.yml} sells as "Allows the bearer to edit waxed
 * signs"; a player without it is refused by {@code Commandeditsign#callSignEvent}, which answers nothing at all. Every
 * other outcome of the command is answered — {@code editsignCommandSetSuccess}, {@code editsignCommandClear},
 * {@code editsignCommandLimit}, {@code editsignCommandTarget} — so the waxed refusal is the one branch where a player
 * holding {@code essence.editsign} reads silence and cannot tell a failed command from a sign the server guards.</p>
 *
 * <p>MockBukkit 4.76.1 does not implement {@code SignStateMock#setWaxed} ("Not implemented"), so a waxed sign cannot be
 * placed in a mock world. The sign is therefore a mocked {@link Sign} state behind a mocked {@link Block}, which is
 * also the tightest fixture available: the only thing the command reads from it is the waxed flag, the block data that
 * says which face is the front, and the lines it writes. The server version is pinned to one that has the waxed-side
 * API, because {@code Commandeditsign#wrapSign} reports {@code isWaxed() == false} below 1.20.1 and the branch would be
 * unreachable. {@code Essence.TESTING} is cleared around each dispatch, because the TESTING override makes every
 * authorization fail.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EditsignWaxedRefusalTest {

    private static final String EDITSIGN_NODE = "essence.editsign";
    private static final String WAXED_EXEMPT_NODE = "essence.editsign.waxed.exempt";

    private Essence ess;
    private ServerMock server;
    private World world;
    private VersionUtil.BukkitVersion realVersion;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("editsignWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.realVersion = VersionUtil.getServerBukkitVersion();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        pinVersion(this.realVersion);
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aPlayerWithoutTheExemptNodeIsToldTheSignIsWaxed() {
        final SignAimingPlayer player = this.player("waxedSignRefused", EDITSIGN_NODE);

        this.dispatch(player);

        final String said = ChatColor.stripColor(messages(player));
        assertFalse(said.contains(ChatColor.stripColor(I18n.tlLiteral("internalError"))),
                "the command threw instead of reaching its waxed-sign branch, so nothing was proved about what the"
                        + " player is told: [" + said + "]");
        assertTrue(said.toLowerCase(Locale.ENGLISH).contains("wax"),
                "/editsign on a waxed sign answered nothing at all: if Commandeditsign#callSignEvent returns on"
                        + " !isAuthorized(essence.editsign.waxed.exempt) without telling the player, then a player who"
                        + " holds essence.editsign reads the same nothing whether the command failed or the sign is"
                        + " waxed, while every other outcome of this command is answered. The player was told: ["
                        + said + "]");
    }

    @Test
    public void aPlayerWithTheExemptNodeEditsTheWaxedSign() {
        final SignAimingPlayer player = this.player("waxedSignAllowed", EDITSIGN_NODE, WAXED_EXEMPT_NODE);

        this.dispatch(player);

        final String said = ChatColor.stripColor(messages(player));
        assertFalse(said.contains(ChatColor.stripColor(I18n.tlLiteral("internalError"))),
                "the command threw instead of reaching its waxed-sign branch, so nothing was proved about the"
                        + " exemption: [" + said + "]");
        assertTrue(said.contains("Set line 1 to \"hello\"."),
                "a player holding essence.editsign.waxed.exempt did not edit the waxed sign: the exemption is the only"
                        + " way to change one, and the player was told: [" + said + "]");
    }

    private SignAimingPlayer player(final String name, final String... nodes) {
        pinVersion(VersionUtil.BukkitVersion.fromString("1.21.8-R0.1-SNAPSHOT"));
        final SignAimingPlayer player = new SignAimingPlayer(this.server, name, this.waxedSign());
        this.server.addPlayer(player);
        this.ess.getUser(player);
        for (final String node : nodes) {
            player.addAttachment(this.ess, node, true);
        }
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

    /** A waxed oak sign whose front face the player is standing on. */
    private Block waxedSign() {
        final Block block = mock(Block.class);
        final Sign state = mock(Sign.class);
        final org.bukkit.block.data.type.Sign data = mock(org.bukkit.block.data.type.Sign.class);
        final SignSide side = mock(SignSide.class);

        when(block.getType()).thenReturn(Material.OAK_SIGN);
        when(block.getState()).thenReturn(state);
        when(state.getType()).thenReturn(Material.OAK_SIGN);
        when(state.getBlock()).thenReturn(block);
        when(state.getLocation()).thenReturn(new Location(this.world, 0, 64, 0));
        when(state.getBlockData()).thenReturn(data);
        when(state.isWaxed()).thenReturn(true);
        when(state.getSide(any(Side.class))).thenReturn(side);
        when(data.getRotation()).thenReturn(BlockFace.NORTH);
        when(side.getLines()).thenReturn(new String[]{"", "", "", ""});
        when(side.getLine(0)).thenReturn("");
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
