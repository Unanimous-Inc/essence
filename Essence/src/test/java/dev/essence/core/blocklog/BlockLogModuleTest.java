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
package dev.essence.core.blocklog;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.commands.EssenceCommand;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the blocklog module: placed and broken blocks are written to {@code blocklog.yml} before they are served, the
 * history is capped by {@code blocklog.max-entries}, {@code /blocklog lookup} prints the entries, a rollback previews
 * and only changes blocks after {@code /blocklog confirm}, a refused write leaves the log unchanged, and the
 * {@code modules.blocklog.enabled} switch refuses the command and stops the listener.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BlockLogModuleTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("blocklogWorld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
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
        TestTeardown.settleAsyncWork(this.server);
        deleteFileOrDirectory(blockLogFile());
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void placeAndBreakAreRecordedInTheFileAndServed() throws Exception {
        final PlayerMock player = this.player("blocklog_digger", "essence.blocklog");
        logBreak(player, 4, 64, 4, Material.STONE);
        logPlace(player, 5, 64, 5, Material.DIRT);

        final List<BlockEntry> entries = this.ess.getBlockLog().entries();
        assertEquals(2, entries.size(), "the two block changes were not both served: " + entries.size());
        assertTrue(entries.get(0).isBreak(), "the first entry is not the break");
        assertEquals("STONE", entries.get(0).getBlock(), "the break was logged with the wrong block");
        assertTrue(entries.get(1).isPlace(), "the second entry is not the placement");
        assertEquals("DIRT", entries.get(1).getBlock(), "the placement was logged with the wrong block");
        final String file = readBlockLogFile();
        assertTrue(file.contains("player-name: blocklog_digger"), "blocklog.yml does not name the player: [" + file + "]");
        assertTrue(file.contains("block: STONE"), "blocklog.yml does not hold the broken block: [" + file + "]");
        assertTrue(file.contains("world: blocklogWorld"), "blocklog.yml does not hold the world: [" + file + "]");
    }

    @Test
    public void entriesSurviveAStoreReload() throws Exception {
        final PlayerMock player = this.player("blocklog_reload", "essence.blocklog");
        logBreak(player, 6, 64, 6, Material.OAK_PLANKS);
        this.ess.reload();
        final List<BlockEntry> entries = this.ess.getBlockLog().entries();
        assertEquals(1, entries.size(), "the entry was not re-read from blocklog.yml on reload");
        assertEquals("OAK_PLANKS", entries.get(0).getBlock(), "the reloaded entry names another block");
    }

    @Test
    public void theHistoryIsCappedByMaxEntries() throws Exception {
        configure("2", "168", "20", "60");
        final PlayerMock player = this.player("blocklog_cap", "essence.blocklog");
        logBreak(player, 1, 64, 1, Material.STONE);
        logBreak(player, 2, 64, 1, Material.STONE);
        logBreak(player, 3, 64, 1, Material.STONE);
        final List<BlockEntry> entries = this.ess.getBlockLog().entries();
        assertEquals(2, entries.size(), "the log kept more than max-entries: " + entries.size());
        assertEquals(2, entries.get(0).getX(), "the oldest entry was not the one dropped");
        assertEquals(3, entries.get(1).getX(), "the newest entry was not kept");
    }

    @Test
    public void lookupNamesTheChanges() throws Exception {
        final PlayerMock player = this.player("blocklog_looker", "essence.blocklog", "essence.blocklog.lookup");
        final PlayerMock target = this.player("blocklog_target", "essence.blocklog");
        logBreak(target, 7, 64, 7, Material.GOLD_BLOCK);

        Essence.TESTING = false;
        try {
            send(player, "blocklog lookup blocklog_target");
            final String said = plain(drain(player));
            assertTrue(said.contains("blocklog_target"), "the lookup did not name the player: [" + said + "]");
            assertTrue(said.contains("GOLD_BLOCK"), "the lookup did not name the block: [" + said + "]");
            assertTrue(said.contains("7, 64, 7"), "the lookup did not name the coordinates: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aLookupWithoutTheLookupNodeSeesNoneOfTheRows() throws Exception {
        final PlayerMock player = this.player("blocklog_norows", "essence.blocklog");
        final PlayerMock target = this.player("blocklog_hidden", "essence.blocklog");
        logBreak(target, 9, 64, 9, Material.DIAMOND_BLOCK);

        Essence.TESTING = false;
        try {
            send(player, "blocklog lookup blocklog_hidden");
            final String said = plain(drain(player));
            assertTrue(said.contains("essence.blocklog.lookup"),
                    "a viewer without the lookup node was not refused naming it: [" + said + "]");
            assertFalse(said.contains("DIAMOND_BLOCK"),
                    "a viewer without the lookup node still saw the history rows: [" + said + "]");
            final List<String> offered = ((EssenceCommand) this.ess.getCommandMap().get("blocklog"))
                    .tabComplete(this.server, new CommandSource(this.ess, player), "blocklog", null,
                            new String[]{""});
            assertTrue(offered.isEmpty(),
                    "a viewer without either node was offered actions: " + offered);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void completionOffersOnlyTheActionsTheSenderHoldsNodesFor() {
        final PlayerMock player = this.player("blocklog_complete", "essence.blocklog",
                "essence.blocklog.lookup");
        Essence.TESTING = false;
        try {
            final List<String> offered = ((EssenceCommand) this.ess.getCommandMap().get("blocklog"))
                    .tabComplete(this.server, new CommandSource(this.ess, player), "blocklog", null,
                            new String[]{""});
            assertEquals(java.util.Collections.singletonList("lookup"), offered,
                    "a lookup-only holder was offered actions they cannot run: " + offered);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void rollbackNeedsAConfirmationAndThenRestoresAndClears() throws Exception {
        final PlayerMock player = this.player("blocklog_rollback", "essence.blocklog", "essence.blocklog.rollback");
        logBreak(player, 8, 64, 8, Material.STONE);
        logPlace(player, 9, 64, 9, Material.DIRT);
        final Block broken = this.world.getBlockAt(8, 64, 8);
        final Block placed = this.world.getBlockAt(9, 64, 9);
        assertEquals(Material.AIR, broken.getType(), "the fixture did not simulate the break");
        assertEquals(Material.DIRT, placed.getType(), "the fixture did not simulate the placement");

        Essence.TESTING = false;
        try {
            send(player, "blocklog rollback blocklog_rollback 5");
            final String preview = plain(drain(player));
            assertTrue(preview.contains("Rollback preview"),
                    "the rollback was not previewed: [" + preview + "]");
            assertEquals(Material.AIR, broken.getType(), "the preview changed the broken block before confirmation");
            assertEquals(Material.DIRT, placed.getType(), "the preview changed the placed block before confirmation");

            send(player, "blocklog confirm");
            final String applied = plain(drain(player));
            assertTrue(applied.contains("Rollback applied"),
                    "the confirmed rollback was not reported: [" + applied + "]");
            assertEquals(Material.STONE, broken.getType(), "the confirmed rollback did not restore the broken block");
            assertEquals(Material.AIR, placed.getType(), "the confirmed rollback did not clear the placed block");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRollbackPreviewCanBeCancelled() throws Exception {
        final PlayerMock player = this.player("blocklog_cancel", "essence.blocklog", "essence.blocklog.rollback");
        logBreak(player, 10, 64, 10, Material.STONE);
        final Block broken = this.world.getBlockAt(10, 64, 10);

        Essence.TESTING = false;
        try {
            send(player, "blocklog rollback blocklog_cancel 5");
            drain(player);
            send(player, "blocklog cancel");
            final String cancelled = plain(drain(player));
            assertTrue(cancelled.contains("cancelled"),
                    "cancelling the preview was not reported: [" + cancelled + "]");
            send(player, "blocklog confirm");
            final String after = plain(drain(player));
            assertTrue(after.contains("no rollback waiting"),
                    "a cancelled preview could still be confirmed: [" + after + "]");
            assertEquals(Material.AIR, broken.getType(), "a cancelled rollback still changed the block");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteLeavesTheLogUnchanged() throws Exception {
        final PlayerMock player = this.player("blocklog_refused", "essence.blocklog");
        logBreak(player, 11, 64, 11, Material.STONE);
        final int before = this.ess.getBlockLog().entries().size();
        deleteFileOrDirectory(blockLogFile());
        assertTrue(blockLogFile().mkdirs(), "the fixture could not replace blocklog.yml with a directory");

        Essence.TESTING = false;
        try {
            assertThrows(IllegalStateException.class, () -> this.ess.getBlockLog().log(player.getUniqueId(),
                    player.getName(), BlockEntry.Action.BREAK, "STONE", new Location(this.world, 12, 64, 12)),
                    "a refused blocklog.yml write was served as if it had been stored");
            logBreak(player, 13, 64, 13, Material.STONE);
            assertEquals(before, this.ess.getBlockLog().entries().size(),
                    "the refused write left the log serving the entry it could not store");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandAndStopsLogging() throws Exception {
        final PlayerMock player = this.player("blocklog_off", "essence.blocklog");
        writeModuleEnabled("blocklog", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            send(player, "blocklog lookup");
            final String refusal = plain(drain(player));
            assertTrue(refusal.contains("disabled"),
                    "with the blocklog module off /blocklog was not refused as disabled: [" + refusal + "]");
            logBreak(player, 14, 64, 14, Material.STONE);
            assertTrue(this.ess.getBlockLog().entries().isEmpty(),
                    "with the blocklog module off the listener still logged a block break");
        } finally {
            Essence.TESTING = true;
        }
    }

    private void configure(final String maxEntries, final String retentionHours, final String lookupLimit,
            final String confirmSeconds) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("blocklog.max-entries", Integer.parseInt(maxEntries));
        config.set("blocklog.retention-hours", Integer.parseInt(retentionHours));
        config.set("blocklog.lookup-limit", Integer.parseInt(lookupLimit));
        config.set("blocklog.confirm-seconds", Integer.parseInt(confirmSeconds));
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
        this.ess.reload();
    }

    private PlayerMock player(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
        this.attachments.add(player.addAttachment(this.ess, "essence.build", true));
        this.attachments.add(player.addAttachment(this.ess, "essence.use", true));
        player.teleport(new Location(this.world, 0, 64, 0));
        return player;
    }

    private void logBreak(final PlayerMock player, final int x, final int y, final int z, final Material material) {
        final Block block = this.world.getBlockAt(x, y, z);
        block.setType(material);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(new BlockBreakEvent(block, player));
        } finally {
            Essence.TESTING = testing;
        }
        block.setType(Material.AIR);
    }

    private void logPlace(final PlayerMock player, final int x, final int y, final int z, final Material material) {
        final Block block = this.world.getBlockAt(x, y, z);
        block.setType(material);
        final Block against = this.world.getBlockAt(x, y - 1, z);
        against.setType(Material.STONE);
        final boolean testing = Essence.TESTING;
        Essence.TESTING = false;
        try {
            this.server.getPluginManager().callEvent(new BlockPlaceEvent(block, block.getState(), against,
                    new ItemStack(material), player, true, EquipmentSlot.HAND));
        } finally {
            Essence.TESTING = testing;
        }
    }

    private void send(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll(String.valueOf((char) 0xA7) + ".", "");
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return said.toString();
    }

    private File blockLogFile() {
        return new File(this.ess.getDataFolder(), "blocklog.yml");
    }

    private String readBlockLogFile() {
        try {
            return new String(Files.readAllBytes(blockLogFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("blocklog.yml was never written", ex);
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

    private void writeModuleEnabled(final String id, final boolean enabled) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", enabled);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }

    private static void deleteFileOrDirectory(final File file) {
        if (file.isDirectory()) {
            final File[] children = file.listFiles();
            if (children != null) {
                for (final File child : children) {
                    deleteFileOrDirectory(child);
                }
            }
        }
        if (file.exists() && !file.delete()) {
            throw new AssertionError("could not clear " + file);
        }
    }
}
