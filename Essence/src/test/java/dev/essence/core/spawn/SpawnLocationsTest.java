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
package dev.essence.core.spawn;

import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.Worlds;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the warp-backed spawn resolution: which warp a group name, the default spawn and the world
 * spawn point resolve to, and that respawn, spawn-on-join and first-join all read through it.
 *
 * <p>The spawn module was removed and its {@code spawn.yml} group storage replaced by warps, so
 * these are the paths every server leans on: a lookup that loses its group name, its fallback to
 * the warp named {@code spawn}, or its final fallback to the world spawn sends players somewhere
 * nobody configured.</p>
 *
 * <p>Spawn-on-join and first-join are driven through {@link AsyncUserDataLoadEvent}, the event the
 * join flow fires with the first-join flag already decided, so no real login is needed.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class SpawnLocationsTest {

    /** A world a spawn warp is set up for, created per test and removed before the spawn is resolved. */
    private static final String GONE_WORLD = "goneWorld";

    /** A second normal world, so a default world other than the room's own can be named. */
    private static final String OTHER_WORLD = "spareWorld";

    private ServerMock server;
    private Essence ess;
    private World world;
    private PlayerMock player;
    private User user;
    private SpawnLocations locations;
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

        this.world = this.server.addSimpleWorld("spawnWorld");
        this.recorder = new TeleportRecorder();
        this.server.getPluginManager().registerEvents(this.recorder, this.ess);

        this.locations = new SpawnLocations(this.ess);
        this.player = this.server.addPlayer("respawner");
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
        this.setSpawnOnJoinGroups(Collections.<String>emptyList());
        this.setNewbieSpawn("none");
        this.removeAllWarps();
        this.removeGoneWorldIfPresent();
        this.removeWorldsFile();
        this.recorder.clear();
        this.player.teleport(this.at(70.5, 68.0, -20.5));
        this.player.clearTeleported();
    }

    @Test
    public void groupSpawnWarpWinsOverTheDefaultSpawnWarp() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        this.ess.getWarps().setWarp("guests", this.at(-100.5, 70.0, 55.5));

        this.assertSameBlock(this.at(-100.5, 70.0, 55.5), this.locations.getSpawn("guests"),
                "a group's spawn resolved to the default spawn warp instead of the group's own warp: if SpawnLocations#getSpawn stopped looking up the group name first, per-group spawn points from the old spawn module silently stop working");
    }

    @Test
    public void missingGroupWarpFallsBackToTheSpawnWarp() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));

        this.assertSameBlock(this.at(10.5, 64.0, 20.5), this.locations.getSpawn("vip"),
                "a group with no warp of its own did not fall back to the warp named spawn: if the 'spawn' fallback in SpawnLocations#getSpawn was dropped, every player outside a configured group respawns at the world spawn instead of the admin's spawn point");
    }

    @Test
    public void groupNameIsLowercasedBeforeTheWarpLookup() throws Exception {
        this.ess.getWarps().setWarp("guests", this.at(-100.5, 70.0, 55.5));

        this.assertSameBlock(this.at(-100.5, 70.0, 55.5), this.locations.getSpawn("GUESTS"),
                "the group name is no longer lowercased before the warp lookup: if SpawnLocations#findWarp dropped its toLowerCase call, a permissions group named in capitals never matches the warp and the group spawn is ignored");
    }

    @Test
    public void spawnFallsBackToTheWorldSpawnWithoutASpawnWarp() {
        for (final World loaded : this.server.getWorlds()) {
            loaded.setSpawnLocation(-321, 65, 123);
        }

        final Location spawn = this.locations.getSpawn(null);

        assertNotNull(spawn, "getSpawn returned no location at all with no warps stored: it must always produce a spawn point");
        assertEquals(-321, spawn.getBlockX(), "the final fallback is no longer the world spawn: if SpawnLocations#getWorldSpawn was dropped, a server with no spawn warp has nowhere to send a respawning player");
        assertEquals(65, spawn.getBlockY(), "the world spawn fallback lost its Y coordinate");
        assertEquals(123, spawn.getBlockZ(), "the world spawn fallback lost its Z coordinate");
    }

    @Test
    public void spawnWarpInAnUnloadedWorldIsRefusedInsteadOfAnotherWorldsSpawn() throws Exception {
        final WorldMock doomed = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("spawn", new Location(doomed, 10.5, 64.0, 20.5));
        this.assertSameBlock(new Location(doomed, 10.5, 64.0, 20.5), this.locations.getSpawn(null),
                "the spawn warp did not resolve while its world was loaded, so the case below would pass for the wrong reason");
        for (final World loaded : this.server.getWorlds()) {
            loaded.setSpawnLocation(-321, 65, 123);
        }

        assertTrue(this.server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");
        final Location spawn = this.locations.getSpawn(null);

        assertNull(spawn, "SpawnLocations#getSpawn answered with a location after the world its spawn warp is set up for "
                + "was removed: it must refuse rather than substitute (the substituted location here would be the world "
                + "spawn of " + this.world.getName() + " at -321,65,123, i.e. a different world from the one the spawn "
                + "warp names, which is the silent wrong-world respawn this change exists to stop)");
    }

    @Test
    public void aGroupWarpInAnUnloadedWorldIsRefusedRatherThanFallingThroughToTheSpawnWarp() throws Exception {
        final WorldMock doomed = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        this.ess.getWarps().setWarp("guests", new Location(doomed, -100.5, 70.0, 55.5));

        assertTrue(this.server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");
        final Location spawn = this.locations.getSpawn("guests");

        assertNull(spawn, "a group whose own warp is set up for an unloaded world resolved to the warp named spawn in "
                + "another world: SpawnLocations#getSpawn has to stop the chain at the group warp it cannot resolve "
                + "instead of answering with a spawn nobody configured for that group");
    }

    @Test
    public void respawnDoesNotSubstituteAnotherWorldForAnUnloadedSpawnWorld() throws Exception {
        final WorldMock doomed = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("spawn", new Location(doomed, 10.5, 64.0, 20.5));
        for (final World loaded : this.server.getWorlds()) {
            loaded.setSpawnLocation(-321, 65, 123);
        }
        assertTrue(this.server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");

        final Location deathSpot = this.at(70.5, 68.0, -20.5);
        final PlayerRespawnEvent event = new PlayerRespawnEvent(this.player, deathSpot, false);
        new SpawnListener(this.ess).onPlayerRespawn(event);

        this.assertSameBlock(deathSpot, event.getRespawnLocation(),
                "respawn replaced the event location after the spawn warp's world was removed: SpawnListener"
                        + "#onPlayerRespawn must leave the event alone (SpawnLocations#getSpawn answers null and logs "
                        + "the world), because setting a location here respawns the player in a world the spawn warp "
                        + "does not name");
        assertTrue(this.recorder.preTeleports().isEmpty(), "respawn resolved a spawn and attempted a teleport although "
                + "the world the spawn warp is set up for is not loaded");
    }

    @Test
    public void spawnOnJoinLeavesThePlayerAloneWhenTheSpawnWorldIsNotLoaded() throws Exception {
        final WorldMock doomed = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("spawn", new Location(doomed, 10.5, 64.0, 20.5));
        this.setSpawnOnJoinGroups(Collections.singletonList("*"));
        assertTrue(this.server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");

        new SpawnListener(this.ess).onUserDataLoad(new AsyncUserDataLoadEvent(this.user, null, false));
        this.server.getScheduler().performTicks(2L);

        assertFalse(this.player.hasTeleported(), "spawn-on-join teleported the player after the spawn warp's world was "
                + "removed: SpawnListener#delayedJoin must skip the teleport when SpawnLocations#getSpawn answers null, "
                + "because the only location left to use would be another world's spawn");
        assertTrue(this.recorder.preTeleports().isEmpty(), "spawn-on-join attempted a teleport into another world: the "
                + "recorded targets are " + this.recorder.preTeleports());
    }

    @Test
    public void firstJoinLeavesThePlayerAloneWhenTheSpawnWorldIsNotLoaded() throws Exception {
        final WorldMock doomed = this.server.addSimpleWorld(GONE_WORLD);
        this.ess.getWarps().setWarp("spawn", new Location(doomed, 10.5, 64.0, 20.5));
        this.setNewbieSpawn("spawn");
        assertTrue(this.server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");

        new SpawnListener(this.ess).onUserDataLoad(new AsyncUserDataLoadEvent(this.user, null, true));
        this.server.getScheduler().performTicks(3L);

        assertTrue(this.recorder.preTeleports().isEmpty(), "first join teleported the player after the spawn warp's world "
                + "was removed: SpawnListener#NewPlayerTeleport must skip the teleport when SpawnLocations#getSpawn "
                + "answers null, because the only location left to use would be another world's spawn; the recorded "
                + "targets are " + this.recorder.preTeleports());
    }

    @Test
    public void respawnResolvesSpawnFromTheWarp() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));

        final PlayerRespawnEvent event = new PlayerRespawnEvent(this.player, this.at(70.5, 68.0, -20.5), false);
        new SpawnListener(this.ess).onPlayerRespawn(event);

        this.assertSameBlock(this.at(10.5, 64.0, 20.5), event.getRespawnLocation(),
                "respawn did not land on the warp named spawn: if SpawnListener#onPlayerRespawn fell back to the event's own location or to the world spawn, the spawn refactor changed where every player respawns");
    }

    @Test
    public void spawnOnJoinSendsThePlayerToTheWarpBackedSpawn() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        this.setSpawnOnJoinGroups(Collections.singletonList("*"));

        new SpawnListener(this.ess).onUserDataLoad(new AsyncUserDataLoadEvent(this.user, null, false));
        this.server.getScheduler().performTicks(2L);

        assertTrue(this.player.hasTeleported(), "spawn-on-join did not move the player at all: if SpawnListener#delayedJoin stopped scheduling the spawn teleport for a joined player, the spawn-on-join setting does nothing");
        this.assertSameBlock(this.at(10.5, 64.0, 20.5), this.player.getLocation(),
                "spawn-on-join sent the player somewhere other than the warp named spawn: if SpawnListener#delayedJoin resolved the user's group instead of going through SpawnLocations#getSpawn, the join spawn and the spawned warp disagree");
    }

    @Test
    public void firstJoinSendsThePlayerToTheWarpBackedSpawn() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        this.setNewbieSpawn("newbies");

        new SpawnListener(this.ess).onUserDataLoad(new AsyncUserDataLoadEvent(this.user, null, true));
        this.server.getScheduler().performTicks(3L);

        this.assertEveryTeleportTargets(this.at(10.5, 64.0, 20.5),
                "first join did not send the new player to the warp named spawn: newbies.spawnpoint names a warp that does not exist here, so if SpawnListener#NewPlayerTeleport stopped resolving it through SpawnLocations#getSpawn (which falls back to the spawn warp), a fresh player lands at the world spawn instead");
    }

    @Test
    public void firstJoinPrefersAWarpNamedAfterTheConfiguredNewbieSpawn() throws Exception {
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        this.ess.getWarps().setWarp("newbies", this.at(-200.5, 71.0, 90.5));
        this.setNewbieSpawn("newbies");

        new SpawnListener(this.ess).onUserDataLoad(new AsyncUserDataLoadEvent(this.user, null, true));
        this.server.getScheduler().performTicks(3L);

        this.assertEveryTeleportTargets(this.at(-200.5, 71.0, 90.5),
                "first join ignored the warp named after newbies.spawnpoint: if SpawnListener#NewPlayerTeleport passed a constant group name instead of ess.getSettings().getNewbieSpawn(), a server's configured first-join spawn warp is never used");
    }

    @Test
    public void theDefaultWorldAnswersWithoutASpawnWarp() {
        final World other = this.otherWorld();
        this.world.setSpawnLocation(-321, 65, 123);
        other.setSpawnLocation(-100, 70, 55);
        this.setDefaultWorld(OTHER_WORLD);

        final Location spawn = this.locations.getSpawn(null);

        this.assertSameBlock(new Location(other, -100, 70, 55), spawn,
                "worlds.yml names " + OTHER_WORLD + " as the default world and there is no spawn warp, so spawn has "
                        + "to be that world's spawn point: falling through to the first normal world on the server "
                        + "instead puts every respawning player in a world nobody named");
    }

    @Test
    public void aSpawnWarpInsideTheDefaultWorldStillAnswers() throws Exception {
        final World other = this.otherWorld();
        this.world.setSpawnLocation(-321, 65, 123);
        other.setSpawnLocation(-100, 70, 55);
        this.setDefaultWorld(this.world.getName());
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));

        this.assertSameBlock(this.at(10.5, 64.0, 20.5), this.locations.getSpawn(null),
                "the default world is the one the spawn warp is already set up for - the state the upgrade writes - "
                        + "so the warp has to keep answering with its own location: anything else moves every player "
                        + "who respawns after the upgrade, which is the invisible migration this file must be");
    }

    @Test
    public void aSpawnWarpOutsideTheDefaultWorldLosesToIt() throws Exception {
        final World other = this.otherWorld();
        other.setSpawnLocation(-100, 70, 55);
        this.setDefaultWorld(OTHER_WORLD);
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));

        final Location spawn = this.locations.getSpawn(null);

        this.assertSameBlock(new Location(other, -100, 70, 55), spawn,
                "the spawn warp is set up for " + this.world.getName() + " while worlds.yml names " + OTHER_WORLD
                        + " as the default world: the default world has to win and the disagreement is logged, "
                        + "because the operator named the world spawn belongs in and the warp was left behind");
    }

    @Test
    public void aGroupSpawnWarpOutsideTheDefaultWorldStillAnswers() throws Exception {
        final World other = this.otherWorld();
        other.setSpawnLocation(-100, 70, 55);
        this.setDefaultWorld(OTHER_WORLD);
        this.ess.getWarps().setWarp("spawn", new Location(other, -100.0, 70.0, 55.0));
        this.ess.getWarps().setWarp("guests", this.at(-200.5, 71.0, 90.5));

        this.assertSameBlock(this.at(-200.5, 71.0, 90.5), this.locations.getSpawn("guests"),
                "a group's own spawn warp is the operator's explicit choice for that group and has to keep answering "
                        + "even when it points out of the default world: applying the default world to group warps "
                        + "would silently overwrite every per-group spawn a server has configured");
    }

    @Test
    public void aDefaultWorldThatIsNotLoadedIsRefused() {
        final WorldMock doomed = this.server.addSimpleWorld(GONE_WORLD);
        this.setDefaultWorld(GONE_WORLD);
        for (final World loaded : this.server.getWorlds()) {
            loaded.setSpawnLocation(-321, 65, 123);
        }
        assertTrue(this.server.removeWorld(doomed), "the world under test has to be gone for this case to mean anything");

        assertNull(this.locations.getSpawn(null),
                "worlds.yml names " + GONE_WORLD + " as the default world and that world is gone: spawn has to be "
                        + "refused and named, not answered with the first normal world's spawn point at -321,65,123, "
                        + "which would send players into a world nobody named");
    }

    /**
     * The second normal world of this test class, created on first use.
     *
     * @return the world
     */
    private World otherWorld() {
        final World existing = this.server.getWorld(OTHER_WORLD);
        return existing != null ? existing : this.server.addSimpleWorld(OTHER_WORLD);
    }

    /**
     * Writes a worlds.yml naming one default world and reloads the store, which is the state an operator has after
     * creating the file by hand.
     *
     * @param worldName the world to record as the default
     */
    private void setDefaultWorld(final String worldName) {
        try {
            Worlds.seed(new File(this.ess.getDataFolder(), Worlds.FILE_NAME), worldName);
        } catch (final IOException failed) {
            throw new AssertionError("the worlds.yml this case needs could not be written", failed);
        }
        this.ess.getWorlds().reloadConfig();
        assertEquals(worldName, this.ess.getWorlds().getDefaultWorldName(),
                "worlds.yml was written with default-world " + worldName + " and the store did not read it back, so "
                        + "the case below would pass for the wrong reason");
    }

    /**
     * Takes worlds.yml away between tests, so a default world one case writes cannot answer for the next one.
     */
    private void removeWorldsFile() {
        final File file = new File(this.ess.getDataFolder(), Worlds.FILE_NAME);
        if (file.exists()) {
            assertTrue(file.delete(), "worlds.yml could not be removed between tests, so the next case starts with a "
                    + "default world it did not set");
        }
        this.ess.getWorlds().reloadConfig();
        assertNull(this.ess.getWorlds().getDefaultWorldName(),
                "the store still names a default world after worlds.yml was removed, so the next case starts with one "
                        + "it did not set");
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    /**
     * Removes the throwaway world a refusal test is set up for, if a failed assertion left it behind: the next test
     * has to be able to create it again under the same name.
     */
    private void removeGoneWorldIfPresent() {
        final World gone = this.server.getWorld(GONE_WORLD);
        if (gone != null) {
            this.server.removeWorld((WorldMock) gone);
        }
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
     * Sets {@code newbies.spawnpoint}, the name first join resolves as a warp. It is read live from the
     * configuration, so setting it here is what the join path sees, and setting it to {@code none} keeps a real join
     * handled in the background from adding a teleport of its own to the recorded events.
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
     * Sets the cached spawn-on-join groups, which {@code SpawnListener} reads through
     * {@code ISettings#getSpawnOnJoinGroups()} rather than from the configuration file on each join.
     *
     * @param groups the groups teleported to spawn on join, {@code "*"} for every group
     */
    private void setSpawnOnJoinGroups(final List<String> groups) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("spawnOnJoinGroups");
            field.setAccessible(true);
            field.set(this.ess.getSettings(), groups);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer caches spawn-on-join groups in a spawnOnJoinGroups field, so spawn-on-join cannot be driven in a test", ex);
        }
    }

    /**
     * Asserts at least one teleport was attempted and that every recorded one targeted {@code expected}. A real join
     * handled in the background can add its own first-join teleport, which resolves through the same lookup and so
     * lands on the same warp; a run of zero teleports, or one aimed anywhere else, fails.
     *
     * @param expected the location every teleport must target
     * @param message what a mismatch means in production terms
     */
    private void assertEveryTeleportTargets(final Location expected, final String message) {
        final List<PreTeleportEvent> teleports = this.recorder.preTeleports();
        assertFalse(teleports.isEmpty(), "no teleport was attempted at all, so nothing resolved the spawn: " + message);
        for (final PreTeleportEvent teleport : teleports) {
            this.assertSameBlock(expected, teleport.getTarget().getLocation(), "a teleport was aimed somewhere else: " + message);
        }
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
     * Records the teleport targets the spawn paths resolve, so a first-join assertion can name the
     * resolved spawn rather than the player's settled position.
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
    }
}
