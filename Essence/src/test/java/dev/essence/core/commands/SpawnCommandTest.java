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

import dev.essence.api.v2.events.UserTeleportSpawnEvent;
import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.perm.IPermissionsHandler;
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
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the warp-backed spawn: {@code /setspawn} is {@code /setwarp spawn} and {@code /spawn} reads
 * the warp named {@code spawn}.
 *
 * <p>The refactor that removed the spawn module left no separate spawn point to fall back on, so a
 * wrong warp name in either command is a behaviour change every server inherits: {@code /setspawn}
 * that writes another name leaves {@code /spawn} reporting spawn as unset, and {@code /spawn} that
 * reads another name sends players to a warp nobody designated as spawn.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnCommandTest {

    /** A world the spawn warp is set up for, created per test and removed before the command runs. */
    private static final String GONE_WORLD = "goneWorld";

    private ServerMock server;
    private Essence ess;
    private World world;
    private PlayerMock player;
    private PlayerMock traveller;
    private User user;
    private Commandsetspawn setspawn;
    private Commandspawn spawn;
    private TeleportRecorder recorder;
    private IPermissionsHandler pluginPermissions;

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
        this.world = this.server.addSimpleWorld("spawnWorld");
        this.recorder = new TeleportRecorder();
        this.server.getPluginManager().registerEvents(this.recorder, this.ess);

        this.setspawn = new Commandsetspawn();
        this.setspawn.setEssence(this.ess);
        this.spawn = new Commandspawn();
        this.spawn.setEssence(this.ess);
        this.pluginPermissions = PermissionBackends.backend(this.ess);

        this.player = this.server.addPlayer("villager");
        this.user = this.ess.getUser(this.player);
        this.traveller = this.server.addPlayer("traveller");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetWarpsAndPlayers() throws Exception {
        Essence.TESTING = true;
        this.removeAllWarps();
        this.recorder.clear();
        this.player.teleport(this.at(40.5, 66.0, -12.5));
        this.traveller.teleport(this.at(-8.5, 66.0, 30.5));
        this.player.clearTeleported();
        this.traveller.clearTeleported();
        this.collectMessages(this.player);
        this.collectMessages(this.traveller);
    }

    @AfterEach
    public void restorePerWarpPermissionAndBackend() {
        this.setPerWarpPermission(false);
        PermissionBackends.use(this.ess, this.pluginPermissions);
        Essence.TESTING = true;
    }

    @Test
    public void setSpawnCreatesTheWarpNamedSpawnAtTheSendersLocation() throws Exception {
        final Location standing = this.player.getLocation().clone();

        this.runAsPlayer(this.setspawn);

        assertTrue(this.ess.getWarps().isWarp("spawn"),
                "/setspawn stored no warp named 'spawn': if Commandsetspawn stopped delegating to Commandsetwarp#setWarp with Commandspawn.SPAWN_WARP, /spawn still reports spawn as unset after an admin sets it");
        this.assertSameBlock(standing, this.ess.getWarps().getWarp("spawn"),
                "/setspawn did not record the sender's location as the spawn warp: if Commandsetspawn#run wrote a constant or another player's location, respawn and /spawn send players to the wrong place");
        assertEquals(1, this.ess.getWarps().getCount(),
                "/setspawn created more than one warp: the spawn point must be the single warp named spawn, not a second store beside it");
    }

    @Test
    public void setSpawnIgnoresItsArguments() throws Exception {
        this.runAsPlayer(this.setspawn, "elsewhere");

        assertTrue(this.ess.getWarps().isWarp("spawn"),
                "/setspawn with an argument no longer defines the warp named 'spawn': if Commandsetspawn#run started passing args[0] to setWarp, the spawn point is whatever the argument names");
        assertFalse(this.ess.getWarps().isWarp("elsewhere"),
                "/setspawn created a warp named by its argument: if Commandsetspawn stopped pinning the name to Commandspawn.SPAWN_WARP, '/setspawn elsewhere' creates an unrelated warp and leaves spawn unset");
    }

    @Test
    public void setSpawnRefusesToMoveTheSpawnWarpWithoutTheOverwriteNode() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.setspawn));

        assertEquals("warpOverwrite", thrown.getTlKey(),
                "/setspawn no longer refuses to move an existing spawn warp without essence.warp.overwrite.spawn: if the overwrite check in Commandsetwarp#setWarp was bypassed for /setspawn, any admin with /setspawn can relocate spawn for every player on every death");
        this.assertSameBlock(this.at(10.5, 64.0, 20.5), this.ess.getWarps().getWarp("spawn"),
                "/setspawn moved the spawn warp despite refusing: the stored location must stay where it was");
    }

    @Test
    public void setSpawnMovesTheSpawnWarpWithTheOverwriteNode() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.warp.overwrite.spawn", true);
        final Location moved = this.at(90.5, 71.0, -55.5);
        this.player.teleport(moved);

        this.runAsPlayer(this.setspawn);

        this.assertSameBlock(moved, this.ess.getWarps().getWarp("spawn"),
                "/setspawn did not move the spawn warp for an admin holding essence.warp.overwrite.spawn: if the overwrite node was spelled from something other than StringUtil.safeString('spawn'), the permission never matches and spawn can only ever be set once");
        assertEquals(1, this.ess.getWarps().getCount(),
                "/setspawn left a second warp behind after moving spawn: the warp count must stay at one");
    }

    @Test
    public void spawnWithoutASpawnWarpTellsThePlayerSpawnIsNotSet() throws Exception {
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.spawn));

        assertEquals("spawnNotSet", thrown.getTlKey(),
                "/spawn on a server with no spawn warp no longer reports spawnNotSet: if Commandspawn#requireSpawnWarp was dropped, the player gets the generic missing-warp error from the teleport future instead of the spawn-specific one");
        assertTrue(this.recorder.preTeleports().isEmpty(),
                "/spawn teleported although no spawn warp exists: if the guard was removed, a fresh server sends players to a fallback they never configured");
        final String guidance = I18n.tlLiteral("spawnNotSet");
        assertTrue(guidance.contains("/setwarp spawn"),
                "the spawnNotSet message no longer tells the admin how to fix it: it must name '/setwarp spawn', the only command that defines a spawn point since the spawn module was removed; text was: " + guidance);
    }

    @Test
    public void spawnWarpInAnUnloadedWorldIsRefusedByNamingTheWorld() throws Exception {
        final WorldMock doomed = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("spawn", new Location(doomed, 10.5, 64.0, 20.5));
        assertTrue(this.server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.spawn));

        assertEquals("spawnWorldNotLoaded", thrown.getTlKey(),
                "Commandspawn#requireSpawnWarp answered /spawn with something other than spawnWorldNotLoaded when the "
                        + "spawn warp exists but its world does not: before this change it answered spawnNotSet, which "
                        + "sends the operator looking for a missing warp that is in fact there");
        assertEquals(GONE_WORLD, thrown.getArgs()[0],
                "Commandspawn#spawnWorldNotLoaded must name the world the spawn warp is recorded in "
                        + "(Warps#getWarpWorld), because that name is the only thing that tells the operator which world "
                        + "to load");
        assertTrue(thrown.getMessage().contains(GONE_WORLD),
                "the refusal must carry the world name through to the player-facing text: " + thrown.getMessage());
        assertTrue(this.recorder.preTeleports().isEmpty(),
                "/spawn attempted a teleport after refusing: nothing may move the player, and in particular nothing may "
                        + "answer with another world's spawn");
    }

    @Test
    public void spawnSendsThePlayerToTheWarpNamedSpawn() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        this.ess.getWarps().setWarp("market", this.at(-40.5, 62.0, 8.5));

        this.runAsPlayer(this.spawn);

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, 20.5), teleport.getTarget().getLocation(),
                "/spawn did not teleport to the warp named 'spawn': if Commandspawn.SPAWN_WARP was changed or the command read another warp, players land at a warp that is not the spawn point");
        final UserTeleportSpawnEvent fired = this.recorder.onlySpawnEvent();
        assertEquals("spawn", fired.getSpawnGroup(),
                "the UserTeleportSpawnEvent no longer names the spawn warp: plugins written against the removed spawn module read this group to decide whether to act");
        this.assertSameBlock(this.at(10.5, 64.0, 20.5), fired.getSpawnLocation(),
                "the UserTeleportSpawnEvent carries a location other than the spawn warp: if the event was built from a different lookup than the teleport uses, listeners cancel or redirect the wrong point");
        assertSame(this.user, fired.getUser(), "the UserTeleportSpawnEvent names a different user than the one teleported");
    }

    @Test
    public void spawnUsesTheStoredSpellingOfTheSpawnWarpNode() throws Exception {
        this.setPerWarpPermission(true);
        this.ess.getWarps().setWarp("Spawn", this.at(10.5, 64.0, 20.5));
        Essence.TESTING = false;
        PermissionBackends.use(this.ess, PermissionBackends.exactWarpNodes("essence.warps.Spawn"));

        this.runAsPlayer(this.spawn);

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        this.assertSameBlock(this.at(10.5, 64.0, 20.5), teleport.getTarget().getLocation(),
                "/spawn was refused or misdirected for the warp stored as 'Spawn' while the sender holds essence.warps.Spawn: if Commandspawn#warpUser built the node from SPAWN_WARP, it asked for essence.warps.spawn, while /warp lists this warp as 'Spawn' and that is the node an operator grants");
    }

    @Test
    public void spawnWithAnArgumentSendsTheNamedPlayerToTheSpawnWarp() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        Essence.TESTING = false;
        this.player.addAttachment(this.ess, "essence.spawn.others", true);

        this.runAsPlayer(this.spawn, this.traveller.getName());

        final PreTeleportEvent teleport = this.recorder.onlyPreTeleport();
        assertEquals(this.traveller.getName(), teleport.getTeleportee().getName(),
                "/spawn <player> teleported someone other than the named player: if Commandspawn#run resolved the argument to the sender, the wrong player is moved");
        this.assertSameBlock(this.at(10.5, 64.0, 20.5), teleport.getTarget().getLocation(),
                "/spawn <player> sent the named player somewhere other than the spawn warp: if the other-player branch built its own warp name, the two /spawn paths disagree");
        assertFalse(this.collectMessages(this.player).contains("essence.spawn.others"),
                "Commandspawn.java:56 must not refuse a sender who holds essence.spawn.others; a refusal naming the "
                        + "node here means the guard read a different node than the one this sender was granted");
    }

    @Test
    public void spawnWithAnArgumentIsRefusedWithoutTheOthersNode() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(this.spawn, this.traveller.getName()));

        assertEquals("noPerm", thrown.getTlKey(),
                "Commandspawn.java:56 answers /spawn <player> with noPerm naming the node the guard above it checks; "
                        + "reverting that line to TranslatableException(\"noAccessCommand\") leaves the operator with "
                        + "\"You do not have access to that command.\" and no node to grant");
        assertEquals("essence.spawn.others", thrown.getArgs()[0],
                "Commandspawn.java:56 passes essence.spawn.others, the node isAuthorized(\"essence.spawn.others\") "
                        + "just read; any other argument names a node this guard never checks");
        assertTrue(thrown.getMessage().contains("essence.spawn.others"),
                "/spawn <player> must tell the sender which node is missing, not just that the command is denied: "
                        + thrown.getMessage());
        assertTrue(this.recorder.preTeleports().isEmpty(), "/spawn <player> teleported without the others node");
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

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    /**
     * Empties the warp store between tests through {@code Warps#removeWarp}, the path a delete takes in production: it
     * cancels a write that a test scheduled moments ago and deletes the warp's file, so nothing is left queued to
     * recreate that file after this and seed the next test with a warp it did not set.
     */
    private void removeAllWarps() throws Exception {
        for (final String name : this.ess.getWarps().getList()) {
            this.ess.getWarps().removeWarp(name);
        }
        this.ess.getWarps().reloadConfig();
        assertEquals(Collections.emptyList(), this.ess.getWarps().getList(),
                "the warp store still holds a warp after teardown, so the next test starts with a warp it did not set");
    }

    /**
     * Sets {@code newbies.spawnpoint}, which decides where first join sends a player and is read live from the
     * configuration. This class does not test first join, so it is set to {@code none} and a real join handled in
     * the background cannot add a teleport of its own to the recorded events.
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
     * Flips {@code per-warp-permission}, which {@code Settings} reads from its live configuration on every call, so
     * the spawn warp's node can be exercised without reloading the plugin.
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

    private String collectMessages(final PlayerMock target) {
        final StringBuilder builder = new StringBuilder();
        String message = target.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = target.nextMessage();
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
     * Records the spawn and teleport events {@code /spawn} fires, so an assertion can name the warp
     * location the command resolved instead of the spot teleport safety settles on.
     */
    public static class TeleportRecorder implements Listener {
        private final List<PreTeleportEvent> preTeleports = Collections.synchronizedList(new ArrayList<PreTeleportEvent>());
        private final List<UserTeleportSpawnEvent> spawnEvents = Collections.synchronizedList(new ArrayList<UserTeleportSpawnEvent>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.preTeleports.add(event);
        }

        @EventHandler
        public void onTeleportSpawn(final UserTeleportSpawnEvent event) {
            this.spawnEvents.add(event);
        }

        public void clear() {
            this.preTeleports.clear();
            this.spawnEvents.clear();
        }

        public List<PreTeleportEvent> preTeleports() {
            return new ArrayList<>(this.preTeleports);
        }

        public PreTeleportEvent onlyPreTeleport() {
            assertEquals(1, this.preTeleports.size(), "expected exactly one teleport so the resolved spawn warp can be read: if /spawn skipped AsyncTeleport#warp, there is no target to check");
            return this.preTeleports.get(0);
        }

        public UserTeleportSpawnEvent onlySpawnEvent() {
            assertEquals(1, this.spawnEvents.size(), "expected exactly one UserTeleportSpawnEvent: if Commandspawn stopped firing it, plugins written against the removed spawn module go silent");
            return this.spawnEvents.get(0);
        }
    }
}
