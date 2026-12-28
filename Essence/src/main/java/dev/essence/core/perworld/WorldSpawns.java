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
package dev.essence.core.perworld;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The per-world spawn store: each world's spawn point in {@code perworld.yml}.
 *
 * <p>A spawn is written to the file before it is served, and a refused write restores the spawns section and throws,
 * so the spawn a player is sent to is always the one the file holds.</p>
 */
public final class WorldSpawns implements IConf {

    public static final String FILE_NAME = "perworld.yml";

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, Location> snapshot = Collections.emptyMap();
    private volatile boolean spawnOnJoin = true;
    private volatile boolean spawnOnRespawn = true;
    private final Object writeLock = new Object();

    public WorldSpawns(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/" + FILE_NAME);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
        this.spawnOnJoin = this.config.getRootNode().node("spawn-on-join").getBoolean(true);
        this.spawnOnRespawn = this.config.getRootNode().node("spawn-on-respawn").getBoolean(true);
    }

    /**
     * Parses {@code perworld.yml} into a candidate without touching the spawns the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root), root.node("spawn-on-join").getBoolean(true),
                root.node("spawn-on-respawn").getBoolean(true));
    }

    /**
     * Makes a candidate this store already parsed the spawns the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.spawns;
        this.spawnOnJoin = candidate.spawnOnJoin;
        this.spawnOnRespawn = candidate.spawnOnRespawn;
        return counts;
    }

    private Map<String, Location> build(final CommentedConfigurationNode root) {
        final Map<String, Location> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("spawns");
        for (final String worldName : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(worldName);
            final World world = Bukkit.getWorld(worldName);
            if (world == null) {
                parsed.put(worldName, new Location(null,
                        node.node("x").getDouble(0D), node.node("y").getDouble(0D), node.node("z").getDouble(0D),
                        (float) node.node("yaw").getDouble(0D), (float) node.node("pitch").getDouble(0D)));
                continue;
            }
            parsed.put(worldName, new Location(world,
                    node.node("x").getDouble(0D), node.node("y").getDouble(0D), node.node("z").getDouble(0D),
                    (float) node.node("yaw").getDouble(0D), (float) node.node("pitch").getDouble(0D)));
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * The live configuration tree this store serves, for the read-only config browser.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    /**
     * Whether a joining player is sent to their world's stored spawn.
     *
     * @return true when the join is redirected
     */
    public boolean isSpawnOnJoin() {
        return this.spawnOnJoin;
    }

    /**
     * Whether a respawning player lands on their world's stored spawn.
     *
     * @return true when the respawn is redirected
     */
    public boolean isSpawnOnRespawn() {
        return this.spawnOnRespawn;
    }

    /** Every stored spawn, keyed by world name. */
    public Map<String, Location> all() {
        return this.snapshot;
    }

    /**
     * The stored spawn of a world, resolved against the loaded world when it exists.
     *
     * @param worldName the world name
     * @return the spawn, or null when the world has none
     */
    public Location spawn(final String worldName) {
        final Location stored = this.snapshot.get(worldName);
        if (stored == null) {
            return null;
        }
        final World world = Bukkit.getWorld(worldName);
        return world == null ? null : new Location(world, stored.getX(), stored.getY(), stored.getZ(),
                stored.getYaw(), stored.getPitch());
    }

    /**
     * Writes a world's spawn to the file before serving it.
     *
     * @param worldName the world name
     * @param location  the spawn location
     * @throws IllegalStateException when the file refused the write
     */
    public void setSpawn(final String worldName, final Location location) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSpawns();
            this.config.setProperty("spawns." + worldName + ".x", location.getX());
            this.config.setProperty("spawns." + worldName + ".y", location.getY());
            this.config.setProperty("spawns." + worldName + ".z", location.getZ());
            this.config.setProperty("spawns." + worldName + ".yaw", (double) location.getYaw());
            this.config.setProperty("spawns." + worldName + ".pitch", (double) location.getPitch());
            writeOrRestore(stored);
            publish();
        }
    }

    /**
     * Removes a world's spawn from the file.
     *
     * @param worldName the world name
     * @return true when there was a spawn to remove
     * @throws IllegalStateException when the file refused the write
     */
    public boolean clearSpawn(final String worldName) {
        if (!this.snapshot.containsKey(worldName)) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode stored = storedSpawns();
            removeNode("spawns", worldName);
            writeOrRestore(stored);
            publish();
            return true;
        }
    }

    private CommentedConfigurationNode storedSpawns() {
        final CommentedConfigurationNode section = this.config.getSection("spawns");
        return section == null ? null : section.copy();
    }

    private void publish() {
        this.snapshot = build(this.config.getRootNode());
    }

    private void removeNode(final Object... path) {
        try {
            this.config.getRootNode().node(path).set(null);
        } catch (final SerializationException impossible) {
            throw new IllegalStateException("could not clear " + FILE_NAME + " at that path", impossible);
        }
    }

    private void writeOrRestore(final CommentedConfigurationNode stored) {
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            final CommentedConfigurationNode section = this.config.getSection("spawns");
            if (section != null && stored != null) {
                section.from(stored);
            }
            throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
        }
    }

    /**
     * What a reload candidate carries: the parsed file and the spawns read from it.
     */
    public static final class Candidate {

        private final transient CommentedConfigurationNode root;
        private final transient Map<String, Location> spawns;
        private final transient boolean spawnOnJoin;
        private final transient boolean spawnOnRespawn;

        Candidate(final CommentedConfigurationNode root, final Map<String, Location> spawns,
                  final boolean spawnOnJoin, final boolean spawnOnRespawn) {
            this.root = root;
            this.spawns = spawns;
            this.spawnOnJoin = spawnOnJoin;
            this.spawnOnRespawn = spawnOnRespawn;
        }
    }
}
