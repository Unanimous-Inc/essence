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
package dev.essence.core.mobstack;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The custom spawners in {@code spawners.yml}.
 *
 * <p>A spawner is registered on the block it marks, keyed by world and block coordinates. A registration is written to
 * the file before the store serves it, and a refused write restores the file to what it held.</p>
 */
public final class Spawners implements IConf {

    public static final String FILE_NAME = "spawners.yml";
    public static final int DEFAULT_INTERVAL = 200;

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<String, SpawnerEntry> snapshot = Collections.emptyMap();
    private final Object writeLock = new Object();

    /**
     * Loads the store from {@code spawners.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Spawners(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * Parses {@code spawners.yml} into a candidate without touching what the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the spawners the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        return counts;
    }

    private static Map<String, SpawnerEntry> build(final CommentedConfigurationNode root) {
        final Map<String, SpawnerEntry> entries = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("spawners");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(key);
            final EntityType type = typeOf(node.node("type").getString(""));
            if (type == null) {
                continue;
            }
            entries.put(key, new SpawnerEntry(key, node.node("world").getString(""), node.node("x").getInt(0),
                    node.node("y").getInt(0), node.node("z").getInt(0), type,
                    node.node("interval").getInt(DEFAULT_INTERVAL), node.node("owner").getString(""),
                    node.node("stack").getInt(1), node.node("tier").getInt(0)));
        }
        return Collections.unmodifiableMap(entries);
    }

    private static EntityType typeOf(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return EntityType.valueOf(raw.toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException notAType) {
            return null;
        }
    }

    /** Every registered spawner. */
    public Collection<SpawnerEntry> all() {
        return this.snapshot.values();
    }

    /**
     * Re-renders the stack hologram of every registered spawner, for when the holograms module is switched back on.
     */
    public void syncHolograms() {
        for (final SpawnerEntry entry : this.snapshot.values()) {
            SpawnerHologram.sync(this.ess, entry);
        }
    }

    /**
     * The spawner registered on a block.
     *
     * @param location any location inside the block
     * @return the spawner, or null when the block carries none
     */
    public SpawnerEntry at(final Location location) {
        return this.snapshot.get(SpawnerEntry.keyOf(location));
    }

    /**
     * Registers or replaces the spawner on a block, writing it to the file before the store serves it.
     *
     * @param location the block to mark
     * @param type the mob to spawn
     * @param intervalTicks the ticks between two spawns, or 0 for the configured default
     * @return the spawner registered
     * @throws IllegalStateException when the file refused the write, with nothing changed
     */
    public SpawnerEntry set(final Location location, final EntityType type, final int intervalTicks) {
        return this.set(location, type, intervalTicks, "");
    }

    /**
     * Registers or replaces the spawner on a block with the player who placed it, writing it to the file before the
     * store serves it.
     *
     * @param location the block to mark
     * @param type the mob to spawn
     * @param intervalTicks the ticks between two spawns, or 0 for the configured default
     * @param owner the uuid of the player who placed the spawner, or an empty string when unknown
     * @return the spawner registered
     * @throws IllegalStateException when the file refused the write, with nothing changed
     */
    public SpawnerEntry set(final Location location, final EntityType type, final int intervalTicks,
                            final String owner) {
        final int interval = intervalTicks > 0 ? intervalTicks : defaultInterval();
        return this.write(location, type, interval, owner, 1, 0);
    }

    /**
     * Raises the stack of the spawner on a block: a spawner of the same type adds its amount to the held stack, a
     * different type replaces the block's spawner, and the stack never passes the cap.
     *
     * @param location the block to mark
     * @param type the mob to spawn
     * @param intervalTicks the ticks between two spawns, or 0 to keep the block's interval or the configured default
     * @param owner the uuid of the player who placed the spawner, or an empty string when unknown
     * @param amount how many spawners are being added, at least one
     * @param cap the most spawners the block may hold, or 0 for no cap
     * @return the spawner registered
     * @throws IllegalStateException when the file refused the write, with nothing changed
     */
    public SpawnerEntry place(final Location location, final EntityType type, final int intervalTicks,
                              final String owner, final int amount, final int cap) {
        return this.place(location, type, intervalTicks, owner, amount, cap, 0);
    }

    /**
     * Raises the stack of the spawner on a block, keeping the higher of the block's tier and the carried one.
     *
     * @param location the block to mark
     * @param type the mob to spawn
     * @param intervalTicks the ticks between two spawns, or 0 to keep the block's interval or the configured default
     * @param owner the uuid of the player who placed the spawner, or an empty string when unknown
     * @param amount how many spawners are being added, at least one
     * @param cap the most spawners the block may hold, or 0 for no cap
     * @param carriedTier the tier the placed item carries, zero for none
     * @return the spawner registered
     * @throws IllegalStateException when the file refused the write, with nothing changed
     */
    public SpawnerEntry place(final Location location, final EntityType type, final int intervalTicks,
                              final String owner, final int amount, final int cap, final int carriedTier) {
        final SpawnerEntry existing = this.at(location);
        final boolean same = existing != null && existing.getType() == type;
        int stack = (same ? existing.getStack() : 0) + Math.max(1, amount);
        if (cap > 0) {
            stack = Math.min(stack, cap);
        }
        final int interval = intervalTicks > 0 ? intervalTicks
                : (same ? existing.getInterval() : defaultInterval());
        final int tier = Math.max(same ? existing.getTier() : 0, Math.max(0, carriedTier));
        return this.write(location, type, interval, owner, stack, tier);
    }

    private SpawnerEntry write(final Location location, final EntityType type, final int interval,
                               final String owner, final int stack, final int tier) {
        final String key = SpawnerEntry.keyOf(location);
        synchronized (this.writeLock) {
            final CommentedConfigurationNode held = this.config.getRootNode().copy();
            final CommentedConfigurationNode node = this.config.getRootNode().node("spawners").node(key);
            try {
                node.node("world").set(location.getWorld().getName());
                node.node("x").set(location.getBlockX());
                node.node("y").set(location.getBlockY());
                node.node("z").set(location.getBlockZ());
                node.node("type").set(type.name());
                node.node("interval").set(interval);
                node.node("owner").set(owner == null ? "" : owner);
                node.node("stack").set(stack);
                node.node("tier").set(tier);
            } catch (final SerializationException impossible) {
                this.config.swap(held);
                throw new IllegalStateException(FILE_NAME + " could not hold that spawner: " + impossible.getMessage(),
                        impossible);
            }
            writeOrRestore(held);
            publish();
            return this.snapshot.get(key);
        }
    }

    /**
     * Removes the spawner on a block, writing the file before the store stops serving it.
     *
     * @param location the marked block
     * @return true when there was a spawner to remove
     * @throws IllegalStateException when the file refused the write, with the spawner kept
     */
    public boolean remove(final Location location) {
        final String key = SpawnerEntry.keyOf(location);
        if (!this.snapshot.containsKey(key)) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode held = this.config.getRootNode().copy();
            try {
                this.config.getRootNode().node("spawners").node(key).set(null);
            } catch (final SerializationException impossible) {
                this.config.swap(held);
                throw new IllegalStateException(FILE_NAME + " could not clear that spawner: " + impossible.getMessage(),
                        impossible);
            }
            writeOrRestore(held);
            publish();
            return true;
        }
    }

    /**
     * Sets the upgrade tier of the spawner on a block, writing it to the file before the store serves it.
     *
     * @param location the marked block
     * @param tier the tier bought, at least zero
     * @return the spawner as it now stands, or null when the block carries none
     * @throws IllegalStateException when the file refused the write, with the old tier kept
     */
    public SpawnerEntry upgrade(final Location location, final int tier) {
        final String key = SpawnerEntry.keyOf(location);
        final SpawnerEntry existing = this.snapshot.get(key);
        if (existing == null) {
            return null;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode held = this.config.getRootNode().copy();
            try {
                this.config.getRootNode().node("spawners").node(key).node("tier").set(Math.max(0, tier));
            } catch (final SerializationException impossible) {
                this.config.swap(held);
                throw new IllegalStateException(FILE_NAME + " could not hold that tier: " + impossible.getMessage(),
                        impossible);
            }
            writeOrRestore(held);
            publish();
            return this.snapshot.get(key);
        }
    }

    private void writeOrRestore(final CommentedConfigurationNode held) {
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.swap(held);
            throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
        }
    }

    private void publish() {
        this.snapshot = build(this.config.getRootNode());
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
    }

    /** The ticks between spawns a spawner registered without one of its own uses. */
    public int defaultInterval() {
        return Math.max(1, settings().getConfig().getInt("mobstack.spawner-interval", DEFAULT_INTERVAL));
    }

    /** One parsed candidate set of spawners, waiting to be applied. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Map<String, SpawnerEntry> snapshot;

        Candidate(final CommentedConfigurationNode root, final Map<String, SpawnerEntry> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
