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

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        this.removeAllWarps();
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

        new SpawnListener(this.ess).onUserDataLoad(new AsyncUserDataLoadEvent(this.user, null, true));
        this.server.getScheduler().performTicks(3L);

        final PreTeleportEvent teleport = this.recorder.only();
        this.assertSameBlock(this.at(10.5, 64.0, 20.5), teleport.getTarget().getLocation(),
                "first join did not send the new player to the warp named spawn: the configured newbie spawn is 'newbies', so if SpawnListener#NewPlayerTeleport stopped resolving it through SpawnLocations#getSpawn (which falls back to the spawn warp), a fresh player lands at the world spawn instead");
    }

    @Test
    public void firstJoinPrefersAWarpNamedAfterTheConfiguredNewbieSpawn() throws Exception {
        assertEquals("newbies", this.ess.getSettings().getNewbieSpawn(),
                "the bundled config no longer points newbies.spawnpoint at a warp named 'newbies', so this case no longer describes the shipped first-join behaviour");
        this.ess.getWarps().setWarp("spawn", this.at(10.5, 64.0, 20.5));
        this.ess.getWarps().setWarp("newbies", this.at(-200.5, 71.0, 90.5));

        new SpawnListener(this.ess).onUserDataLoad(new AsyncUserDataLoadEvent(this.user, null, true));
        this.server.getScheduler().performTicks(3L);

        final PreTeleportEvent teleport = this.recorder.only();
        this.assertSameBlock(this.at(-200.5, 71.0, 90.5), teleport.getTarget().getLocation(),
                "first join ignored the warp named after newbies.spawnpoint: if SpawnListener#NewPlayerTeleport passed a constant group name instead of ess.getSettings().getNewbieSpawn(), a server's configured first-join spawn warp is never used");
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    private void removeAllWarps() throws Exception {
        for (final String name : new ArrayList<>(this.ess.getWarps().getList())) {
            this.ess.getWarps().removeWarp(name);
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

        public PreTeleportEvent only() {
            assertEquals(1, this.preTeleports.size(), "expected exactly one first-join teleport so the resolved spawn can be read: if the new-player teleport stopped going through AsyncTeleport, there is no target to check");
            return this.preTeleports.get(0);
        }
    }
}
