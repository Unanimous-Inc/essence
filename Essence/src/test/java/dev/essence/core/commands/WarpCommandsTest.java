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
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the warp commands against {@code Warps} storage: what {@code /setwarp} writes, what
 * {@code /warp} reads back and where it sends the player, the refusal for a warp that does not
 * exist, and the per-warp permission gate.
 *
 * <p>The teleport target is read from {@link PreTeleportEvent} rather than from the player's
 * position: that event carries the location resolved out of the warp file before teleport safety
 * moves the player off an empty block, so it names the stored warp instead of whatever the safety
 * search picked nearby.</p>
 *
 * <p>One server and one plugin load for the class, as in {@code CommandtpposTest}: enabling Essence
 * registers the whole command and permission set, and repeating that per test method exhausts the
 * test worker heap.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class WarpCommandsTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private PlayerMock player;
    private User user;
    private Commandsetwarp setwarp;
    private Commanddelwarp delwarp;
    private Commandwarp warp;
    private TeleportRecorder recorder;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.setNewbieSpawn("none");
        this.world = this.server.addSimpleWorld("warpWorld");
        this.recorder = new TeleportRecorder();
        this.server.getPluginManager().registerEvents(this.recorder, this.ess);

        this.setwarp = new Commandsetwarp();
        this.setwarp.setEssence(this.ess);
        this.delwarp = new Commanddelwarp();
        this.delwarp.setEssence(this.ess);
        this.warp = new Commandwarp();
        this.warp.setEssence(this.ess);

        this.player = this.server.addPlayer("warper");
        this.user = this.ess.getUser(this.player);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetWarpsAndPlayer() throws Exception {
        Essence.TESTING = true;
        this.setPerWarpPermission(false);
        this.removeAllWarps();
        this.recorder.clear();
        this.player.teleport(this.at(100.5, 70.0, 200.5));
        this.player.clearTeleported();
        this.collectMessages();
    }

    @AfterEach
    public void restorePerWarpPermission() {
        this.setPerWarpPermission(false);
        Essence.TESTING = true;
    }

    @Test
    public void setWarpStoresTheSendersLocation() throws Exception {
        final Location standing = this.player.getLocation().clone();

        this.runAsPlayer(this.setwarp, "market");

        assertTrue(this.ess.getWarps().isWarp("market"),
                "/setwarp left no warp named 'market': if Commandsetwarp#setWarp stopped calling Warps#setWarp(user, name, user.getLocation()), the command reports success without storing a warp");
        this.assertSameBlock(standing, this.ess.getWarps().getWarp("market"),
                "/setwarp did not store the sender's location: if Commandsetwarp#setWarp wrote a constant location instead of user.getLocation(), the warp exists but /warp sends players somewhere else");
    }

    @Test
    public void warpSendsThePlayerToTheStoredWarpLocation() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        this.runAsPlayer(this.warp, "market");

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                "/warp did not resolve the stored warp location: if Commandwarp#warpUser passed a name other than its argument to AsyncTeleport#warp, or Warps#getWarp stopped reading the saved location, the player is sent somewhere other than where /setwarp put them");
    }

    @Test
    public void warpMatchesTheStoredWarpNameCaseInsensitively() throws Exception {
        this.ess.getWarps().setWarp("Market", this.at(10.5, 64.0, -30.5));

        this.runAsPlayer(this.warp, "market");

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                "/warp no longer matches a warp name case-insensitively: if Warps stopped looking names up through StringIgnoreCase, '/warp market' misses the warp stored as 'Market' and the lookup fails");
    }

    @Test
    public void warpWithAnUnknownNameIsRefusedAsAMissingWarp() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, -30.5));

        this.runAsPlayer(this.warp, "atlantis");

        final String messages = this.collectMessages();
        assertTrue(messages.toLowerCase().contains("does not exist"), "/warp did not tell the player the warp is missing: if AsyncTeleport#warp stopped completing the future with WarpNotFoundException, the refusal no longer reaches the sender; messages were: " + messages);
        assertTrue(this.recorder.preTeleports().isEmpty(),
                "/warp teleported for a warp that does not exist: if Commandwarp stopped handing the unknown name to AsyncTeleport#warp, or a fallback to the spawn warp was added, the player is moved despite the refusal");
        assertFalse(this.player.hasTeleported(), "/warp moved the player for a warp that does not exist");
    }

    @Test
    public void delWarpRemovesTheWarp() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        this.awaitWarpFile("market");

        this.runDelWarp("market");

        assertFalse(this.ess.getWarps().isWarp("market"),
                "/delwarp left the warp in place: if Commanddelwarp#run stopped calling Warps#removeWarp, the warp file survives and /warp still finds it");
        assertThrows(WarpNotFoundException.class, () -> this.ess.getWarps().getWarp("market"),
                "/delwarp removed the name but the stored location is still readable: if Warps#removeWarp only dropped the map entry without deleting the file, a reload brings the warp back");
    }

    @Test
    public void delWarpWithAnUnknownNameIsRefused() throws Exception {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runDelWarp("atlantis"));
        assertEquals("warpNotExist", thrown.getTlKey(),
                "/delwarp no longer refuses an unknown warp with warpNotExist: if the existence check before Warps#removeWarp was dropped, the failure surfaces as a delete error instead");
    }

    @Test
    public void setWarpRefusesToOverwriteWithoutTheOverwriteNode() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.setwarp, "market"));

        assertEquals("warpOverwrite", thrown.getTlKey(),
                "/setwarp no longer refuses to move an existing warp without the overwrite node: if Commandsetwarp#setWarp dropped the essence.warp.overwrite.<name> check, any player with /setwarp can move every warp");
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), this.ess.getWarps().getWarp("market"),
                "/setwarp moved the warp before refusing: the stored location must be the one from the refused call's predecessor");
    }

    @Test
    public void warpListNamesTheStoredWarps() throws Exception {
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        this.ess.getWarps().setWarp("harbour", this.at(-4.5, 62.0, 12.5));
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.warp.list", true);

        this.runAsPlayer(this.warp);

        final String messages = this.collectMessages();
        assertTrue(messages.contains("market"), "/warp with no arguments did not list a stored warp: if Commandwarp#warpList stopped reading Warps#getList, the listing is empty; messages were: " + messages);
        assertTrue(messages.contains("harbour"), "/warp with no arguments listed only some warps: messages were: " + messages);
    }

    @Test
    public void warpListOnAServerWithoutWarpsReportsThatNoneAreDefined() throws Exception {
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.warp.list", true);

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.warp));

        assertEquals("noWarpsDefined", thrown.getTlKey(),
                "/warp with no warps stored no longer reports noWarpsDefined: if Commandwarp#warpList dropped its emptiness check, a fresh server answers with an empty warp list instead of telling the admin to create one");
    }

    @Test
    public void perWarpPermissionBlocksAWarpTheSenderMayNotUse() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.warp, "market"));

        assertEquals("warpUsePermission", thrown.getTlKey(),
                "/warp no longer checks essence.warps.<name> while per-warp-permission is on: if the gate in Commandwarp#warpUser was dropped, any warp is usable by anyone");
        assertTrue(this.recorder.preTeleports().isEmpty(), "/warp teleported a player who does not hold essence.warps.market");
    }

    @Test
    public void perWarpPermissionAllowsAWarpTheSenderMayUse() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("market", this.at(10.5, 64.0, -30.5));
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.warps.market", true);

        this.runAsPlayer(this.warp, "market");

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, -30.5), teleport.getTarget().getLocation(),
                "/warp refused or misdirected a warp the sender holds essence.warps.market for: if the gate looked up a different node than 'essence.warps.' + name, a permitted warp never resolves");
    }

    /**
     * Runs a player command the way the dispatcher would, minus the dispatcher's own charge.
     *
     * @param command the command to run
     * @param args the command arguments
     * @throws Exception whatever the command failed with, {@code NoChargeException} aside
     */
    private void runAsPlayer(final EssenceCommand command, final String... args) throws Exception {
        try {
            command.run(this.server, this.user, command.getName(), args);
        } catch (final NoChargeException ignored) {
            // The command defers its charge to the teleport, which is what the assertions read.
        }
    }

    private void runDelWarp(final String... args) throws Exception {
        this.delwarp.run(this.server, new CommandSource(this.ess, this.player), this.delwarp.getName(), args);
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    /**
     * Empties the warp store between tests by deleting the warp files and reloading, rather than through
     * {@code Warps#removeWarp}: the file for a warp set moments ago may still be queued for writing, and going
     * through the store would make every test depend on that write having landed.
     */
    private void removeAllWarps() {
        final File warpsFolder = new File(this.ess.getDataFolder(), "warps");
        final File[] files = warpsFolder.listFiles();
        if (files != null) {
            for (final File file : files) {
                file.delete();
            }
        }
        this.ess.getWarps().reloadConfig();
    }

    /**
     * Waits for the warp file {@code Warps#setWarp} schedules through {@code EssenceConfiguration#save}, which
     * writes on a background thread, so a delete that follows the write sees the file it is asked to remove.
     *
     * @param name the warp name
     */
    private void awaitWarpFile(final String name) {
        final File file = new File(new File(this.ess.getDataFolder(), "warps"), StringUtil.sanitizeFileName(name) + ".yml");
        final long deadline = System.currentTimeMillis() + 10_000L;
        while (!file.isFile() && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertTrue(file.isFile(),
                "the warp file " + file + " never appeared after /setwarp: Warps#setWarp only schedules its write through EssenceConfiguration#save, so a delete or reload that follows immediately reads a folder the write has not reached yet");
    }

    /**
     * Sets {@code newbies.spawnpoint}, which decides where first join sends a player and is read live from the
     * configuration. The classes that do not test first join set it to {@code none} so a real join handled in the
     * background cannot add a teleport of its own to the recorded events.
     *
     * @param name the warp name first join resolves, or {@code none}
     */
    private void setNewbieSpawn(final String name) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("newbies.spawnpoint", name);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field, so newbies.spawnpoint cannot be set for the test", ex);
        }
    }

    /**
     * Flips {@code per-warp-permission}, which {@code Settings} reads from its live configuration on
     * every call, so the gate can be exercised without reloading the plugin.
     *
     * @param value whether per-warp permissions are enforced
     */
    private void setPerWarpPermission(final boolean value) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("per-warp-permission", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field, so per-warp-permission cannot be toggled", ex);
        }
    }

    private String collectMessages() {
        final StringBuilder builder = new StringBuilder();
        String message = this.player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = this.player.nextMessage();
        }
        return builder.toString();
    }

    private void assertSameBlock(final Location expected, final Location actual, final String message) {
        assertNotNull(actual, message);
        assertNotNull(actual.getWorld(), message + " (the location has no world)");
        assertEquals(expected.getWorld().getName(), actual.getWorld().getName(), message);
        assertEquals(expected.getBlockX(), actual.getBlockX(), message);
        assertEquals(expected.getBlockY(), actual.getBlockY(), message);
        assertEquals(expected.getBlockZ(), actual.getBlockZ(), message);
    }

    /**
     * Records the teleport targets {@code AsyncTeleport} resolves, so an assertion can name the
     * location the warp lookup produced rather than the spot teleport safety settles on.
     */
    public static class TeleportRecorder implements Listener {
        private final List<PreTeleportEvent> preTeleports = Collections.synchronizedList(new ArrayList<PreTeleportEvent>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.preTeleports.add(event);
        }

        public void clear() {
            this.preTeleports.clear();
        }

        public List<PreTeleportEvent> preTeleports() {
            return new ArrayList<>(this.preTeleports);
        }

        public PreTeleportEvent onlyPreTeleport() {
            assertEquals(1, this.preTeleports.size(), "expected exactly one teleport so the resolved warp location can be read: if the command skipped AsyncTeleport#warp, there is no target to check");
            return this.preTeleports.get(0);
        }
    }
}
