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
package dev.essence.core.warps;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the warp categories and the warp signs bound by the {@code /warps} command: the listing names only the warps
 * the viewer may use, a category with nothing visible in it is not named, an admin's category/icon/title edit lands
 * in the warp's file (and a refused write keeps the old value and says so), a bound sign carries the warp on its
 * second line, and the {@code modules.warps} switch stops the command.
 *
 * <p>One plugin load for the class; each case clears the warps folder and restores the shipped config.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WarpMenuTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.world = this.server.addSimpleWorld("warpsworld");
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        clearWarps();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void theWarpsListHidesAProtectedWarpFromAPlayerWithoutItsNode() throws Exception {
        writeWarp("alpha", "default");
        writeWarp("beta", "default");
        writeConfigBoolean("per-warp-permission", true);
        this.ess.reload();
        final PlayerMock viewer = addPlayer("warps_viewer_one");
        granted(viewer, "essence.warps");
        granted(viewer, "essence.warps.alpha");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(viewer, "warps list");
            assertTrue(out.contains("alpha"), "the warp the viewer may use was not listed: " + out);
            assertFalse(out.contains("beta"), "a warp the viewer lacks the node for was listed: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aListingForOneCategoryNamesOnlyThatCategorysWarps() throws Exception {
        writeWarp("alpha", "default");
        writeWarp("beta", "pvp");
        this.ess.reload();
        final PlayerMock viewer = addPlayer("warps_viewer_two");
        granted(viewer, "essence.warps");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(viewer, "warps list pvp");
            assertTrue(out.contains("beta"), "the warp in the asked category was not listed: " + out);
            assertFalse(out.contains("alpha"), "a warp of another category was listed: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aCategoryWithNoWarpTheViewerMayUseIsNotListed() throws Exception {
        writeWarp("alpha", "default");
        writeWarp("beta", "pvp");
        writeConfigBoolean("per-warp-permission", true);
        this.ess.reload();
        final PlayerMock viewer = addPlayer("warps_viewer_three");
        granted(viewer, "essence.warps");
        granted(viewer, "essence.warps.alpha");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(viewer, "warps categories");
            assertTrue(out.contains("default"), "the category the viewer has a warp in was not listed: " + out);
            assertFalse(out.contains("pvp"), "a category with no visible warp was listed: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anAdminSetsTheCategoryIconAndTitleOfAWarp() throws Exception {
        writeWarp("alpha", "default");
        this.ess.reload();
        final PlayerMock admin = addPlayer("warps_admin_four");
        granted(admin, "essence.warps");
        granted(admin, "essence.warps.admin");

        Essence.TESTING = false;
        try {
            dispatch(admin, "warps category alpha pvp");
            dispatch(admin, "warps icon alpha DIAMOND");
            dispatch(admin, "warps title alpha Alpha Spawn");

            final YamlConfiguration file = warpFile("alpha");
            assertEquals("pvp", file.getString("category"),
                    "the category edit did not land in the warp's file");
            assertEquals("DIAMOND", file.getString("icon"),
                    "the icon edit did not land in the warp's file");
            assertEquals("Alpha Spawn", file.getString("title"),
                    "the title edit did not land in the warp's file");

            drain(admin);
            final String info = dispatchForOutput(admin, "warps info alpha");
            assertTrue(info.contains("pvp"), "the info line does not name the category: " + info);
            assertTrue(info.contains("DIAMOND"), "the info line does not name the icon: " + info);
            assertTrue(info.contains("Alpha Spawn"), "the info line does not name the title: " + info);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWarpWriteKeepsTheCategoryAndSaysSo() throws Exception {
        writeWarp("alpha", "default");
        this.ess.reload();
        final PlayerMock admin = addPlayer("warps_admin_five");
        granted(admin, "essence.warps");
        granted(admin, "essence.warps.admin");
        final File warp = new File(this.ess.getDataFolder(), "warps/alpha.yml");
        assertTrue(warp.delete(), "the fixture could not clear the warp file to stand a directory in its place");
        assertTrue(warp.mkdir(), "the fixture could not stand a directory where the warp file goes");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(admin, "warps category alpha pvp");
            assertTrue(out.contains("could not save"), "the refused write was not answered with the refusal: " + out);
            final String info = dispatchForOutput(admin, "warps info alpha");
            assertTrue(info.contains("default"),
                    "a refused write still changed the category the store serves: " + info);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void bindingASignToAWarpWritesTheWarpOnItsSecondLine() throws Exception {
        writeWarp("alpha", "default");
        this.ess.reload();
        final PlayerMock admin = addPlayer("warps_admin_six");
        granted(admin, "essence.warps");
        granted(admin, "essence.warps.admin");
        final Block block = this.world.getBlockAt(4, 64, 4);
        block.setType(Material.OAK_SIGN);

        Essence.TESTING = false;
        try {
            dispatch(admin, "warps sign alpha 4 64 4");
            final Sign sign = (Sign) block.getState();
            assertEquals("[Warp]", sign.getLine(0), "the bound sign does not read as a warp sign");
            assertEquals("alpha", sign.getLine(1), "the bound sign does not name the warp");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theWarpsModuleToggleGatesTheListing() throws Exception {
        writeWarp("alpha", "default");
        writeConfigBoolean("modules.warps.enabled", false);
        this.ess.reload();
        final PlayerMock viewer = addPlayer("warps_viewer_seven");
        granted(viewer, "essence.warps");

        Essence.TESTING = false;
        try {
            final String out = dispatchForOutput(viewer, "warps list");
            assertFalse(out.contains("alpha"), "a warp was listed while the warps module was switched off: " + out);
        } finally {
            Essence.TESTING = true;
        }
    }

    private PlayerMock addPlayer(final String name) throws Exception {
        final PlayerMock player = this.server.addPlayer(name);
        final User user = this.ess.getUser(player);
        user.setMoney(new BigDecimal("1000"));
        return player;
    }

    private void granted(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    private void dispatch(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private String dispatchForOutput(final PlayerMock player, final String command) {
        drain(player);
        this.server.dispatchCommand(player, command);
        return drain(player);
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    private File warpsFolder() {
        return new File(this.ess.getDataFolder(), "warps");
    }

    private File warpPath(final String name) {
        return new File(warpsFolder(), name + ".yml");
    }

    private void writeWarp(final String name, final String category) {
        final File folder = warpsFolder();
        if (!folder.exists() && !folder.mkdirs()) {
            throw new AssertionError("could not create the warps folder");
        }
        final String warp = "name: " + name + System.lineSeparator()
                + "world: " + this.world.getName() + System.lineSeparator()
                + "x: 10.5" + System.lineSeparator()
                + "y: 64.0" + System.lineSeparator()
                + "z: -30.5" + System.lineSeparator()
                + "yaw: 0.0" + System.lineSeparator()
                + "pitch: 0.0" + System.lineSeparator()
                + "category: " + category + System.lineSeparator();
        try {
            Files.write(warpPath(name).toPath(), warp.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write the fixture warp " + name, ex);
        }
    }

    private YamlConfiguration warpFile(final String name) {
        return YamlConfiguration.loadConfiguration(warpPath(name));
    }

    private void clearWarps() {
        final File folder = warpsFolder();
        final File[] files = folder.listFiles();
        if (files == null) {
            return;
        }
        for (final File file : files) {
            if (file.isDirectory()) {
                final File[] inner = file.listFiles();
                if (inner != null) {
                    for (final File child : inner) {
                        child.delete();
                    }
                }
            }
            file.delete();
        }
    }

    private void writeConfigBoolean(final String path, final boolean value) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }
}
