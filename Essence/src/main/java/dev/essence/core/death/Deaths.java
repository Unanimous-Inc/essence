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
package dev.essence.core.death;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.core.items.ItemStackSerializer;
import org.bukkit.Location;
import org.bukkit.inventory.ItemStack;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Corpses and temporary death bans read from {@code deaths.yml}.
 *
 * <p>Every write happens before the served snapshot changes; a refused write restores the previous section so no
 * corpse or ban is served that the file does not hold.</p>
 */
public final class Deaths implements IConf {

    public static final String FILE_NAME = "deaths.yml";

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Map<UUID, Corpse> corpses = Collections.emptyMap();
    private volatile Map<UUID, Long> bans = Collections.emptyMap();
    private final Object writeLock = new Object();

    /**
     * Loads corpses and bans from {@code deaths.yml}, creating the shipped file on first run.
     *
     * @param ess the plugin
     */
    public Deaths(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/deaths.yml");
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        final CommentedConfigurationNode root = this.config.getRootNode();
        this.corpses = buildCorpses(root);
        this.bans = buildBans(root);
    }

    /**
     * Parses {@code deaths.yml} into a candidate without touching the served snapshot.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, buildCorpses(root), buildBans(root));
    }

    /**
     * Makes a candidate this store already parsed the served snapshot.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.corpses = candidate.corpses;
        this.bans = candidate.bans;
        return counts;
    }

    private static Map<UUID, Corpse> buildCorpses(final CommentedConfigurationNode root) {
        final Map<UUID, Corpse> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("deaths");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (final IllegalArgumentException refused) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": death '" + key + "' is not a player UUID and is ignored");
                continue;
            }
            final CommentedConfigurationNode node = section.node(key);
            final List<ItemStack> items = new ArrayList<>();
            for (final CommentedConfigurationNode itemNode : node.node("items").childrenList()) {
                final String yaml = itemNode.getString();
                if (yaml == null) {
                    continue;
                }
                try {
                    final ItemStack item = ItemStackSerializer.fromYaml(yaml);
                    if (item != null) {
                        items.add(item);
                    }
                } catch (final IllegalArgumentException refused) {
                    Essence.getWrappedLogger().warning(FILE_NAME + ": an item of death '" + key
                            + "' could not be read: " + refused.getMessage());
                }
            }
            if (items.isEmpty()) {
                continue;
            }
            parsed.put(uuid, new Corpse(uuid, node.node("world").getString(""), node.node("x").getDouble(0D),
                    node.node("y").getDouble(0D), node.node("z").getDouble(0D), items, node.node("stored-at").getLong(0L)));
        }
        return Collections.unmodifiableMap(parsed);
    }

    private static Map<UUID, Long> buildBans(final CommentedConfigurationNode root) {
        final Map<UUID, Long> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("bans");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            try {
                parsed.put(UUID.fromString(key), section.node(key).getLong(0L));
            } catch (final IllegalArgumentException refused) {
                Essence.getWrappedLogger().warning(FILE_NAME + ": ban '" + key + "' is not a player UUID and is ignored");
            }
        }
        return Collections.unmodifiableMap(parsed);
    }

    /**
     * The stored corpse of a player, or null.
     *
     * @param player the owner
     * @return the corpse, or null
     */
    public Corpse corpse(final UUID player) {
        return this.corpses.get(player);
    }

    /**
     * Every stored corpse keyed by owner.
     *
     * @return the corpses
     */
    public Map<UUID, Corpse> corpses() {
        return this.corpses;
    }

    /**
     * Whether a player already has a stored corpse waiting to be claimed.
     *
     * @param player the owner
     * @return true when a corpse is stored
     */
    public boolean hasCorpse(final UUID player) {
        return this.corpses.containsKey(player);
    }

    /**
     * Stores a corpse and writes it before serving it.
     *
     * @param player the owner
     * @param location where the player died
     * @param items the dropped items
     * @throws IllegalStateException when a corpse is already stored or the file refused the write; the snapshot is
     *     left unchanged
     */
    public void storeCorpse(final UUID player, final Location location, final List<ItemStack> items) {
        final List<String> serialized = new ArrayList<>();
        for (final ItemStack item : items) {
            if (item != null) {
                serialized.add(ItemStackSerializer.toYaml(item));
            }
        }
        final Corpse corpse = new Corpse(player, location.getWorld() == null ? "" : location.getWorld().getName(),
                location.getX(), location.getY(), location.getZ(), new ArrayList<>(items), System.currentTimeMillis());
        synchronized (this.writeLock) {
            if (this.corpses.containsKey(player)) {
                throw new IllegalStateException(FILE_NAME + ": " + player
                        + " already has a stored corpse, so the new one was not stored");
            }
            final CommentedConfigurationNode deaths = this.config.getRootNode().node("deaths");
            final CommentedConfigurationNode backup = deaths.copy();
            final String key = player.toString();
            this.config.setProperty("deaths." + key + ".world", corpse.world());
            this.config.setProperty("deaths." + key + ".x", corpse.x());
            this.config.setProperty("deaths." + key + ".y", corpse.y());
            this.config.setProperty("deaths." + key + ".z", corpse.z());
            this.config.setProperty("deaths." + key + ".stored-at", corpse.storedAt());
            this.config.setProperty("deaths." + key + ".items", serialized);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                deaths.from(backup);
                throw new IllegalStateException(FILE_NAME + " refused the corpse write of " + player + ": "
                        + refused.getMessage(), refused);
            }
            final Map<UUID, Corpse> next = new LinkedHashMap<>(this.corpses);
            next.put(player, corpse);
            this.corpses = Collections.unmodifiableMap(next);
        }
    }

    /**
     * Removes a stored corpse and writes the removal before serving it.
     *
     * @param player the owner
     * @return the removed corpse, or null when there is none
     * @throws IllegalStateException when the file refused the write; the snapshot is left unchanged
     */
    public Corpse takeCorpse(final UUID player) {
        final Corpse existing = this.corpses.get(player);
        if (existing == null) {
            return null;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode deaths = this.config.getRootNode().node("deaths");
            final CommentedConfigurationNode backup = deaths.copy();
            deaths.node(player.toString()).raw(null);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                deaths.from(backup);
                throw new IllegalStateException(FILE_NAME + " refused removing the corpse of " + player + ": "
                        + refused.getMessage(), refused);
            }
            final Map<UUID, Corpse> next = new LinkedHashMap<>(this.corpses);
            next.remove(player);
            this.corpses = Collections.unmodifiableMap(next);
            return existing;
        }
    }

    /**
     * The epoch millisecond at which a player's death ban ends, or null when there is none.
     *
     * @param player the player
     * @return the expiry, or null
     */
    public Long banExpiry(final UUID player) {
        return this.bans.get(player);
    }

    /**
     * Bans a player until the given epoch millisecond and writes the ban before serving it.
     *
     * @param player the player
     * @param expiresAt the expiry instant
     * @throws IllegalStateException when the file refused the write; the snapshot is left unchanged
     */
    public void ban(final UUID player, final long expiresAt) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode bansNode = this.config.getRootNode().node("bans");
            final CommentedConfigurationNode backup = bansNode.copy();
            this.config.setProperty("bans." + player + "", expiresAt);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                bansNode.from(backup);
                throw new IllegalStateException(FILE_NAME + " refused the death ban of " + player + ": "
                        + refused.getMessage(), refused);
            }
            final Map<UUID, Long> next = new LinkedHashMap<>(this.bans);
            next.put(player, expiresAt);
            this.bans = Collections.unmodifiableMap(next);
        }
    }

    /**
     * Removes a player's death ban and writes the removal before serving it.
     *
     * @param player the player
     * @return true when a ban was removed
     * @throws IllegalStateException when the file refused the write; the snapshot is left unchanged
     */
    public boolean unban(final UUID player) {
        if (!this.bans.containsKey(player)) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode bansNode = this.config.getRootNode().node("bans");
            final CommentedConfigurationNode backup = bansNode.copy();
            bansNode.node(player.toString()).raw(null);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException | RuntimeException refused) {
                bansNode.from(backup);
                throw new IllegalStateException(FILE_NAME + " refused lifting the death ban of " + player + ": "
                        + refused.getMessage(), refused);
            }
            final Map<UUID, Long> next = new LinkedHashMap<>(this.bans);
            next.remove(player);
            this.bans = Collections.unmodifiableMap(next);
            return true;
        }
    }

    /** A stored corpse: the owner, where they died, the dropped items and when it was stored. */
    public static final class Corpse {
        private final UUID player;
        private final String world;
        private final double x;
        private final double y;
        private final double z;
        private final List<ItemStack> items;
        private final long storedAt;

        Corpse(final UUID player, final String world, final double x, final double y, final double z,
                final List<ItemStack> items, final long storedAt) {
            this.player = player;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.items = items;
            this.storedAt = storedAt;
        }

        /**
         * The corpse owner.
         *
         * @return the owner
         */
        public UUID player() {
            return this.player;
        }

        /**
         * The world name where the player died.
         *
         * @return the world name
         */
        public String world() {
            return this.world;
        }

        /**
         * The death X coordinate.
         *
         * @return the x coordinate
         */
        public double x() {
            return this.x;
        }

        /**
         * The death Y coordinate.
         *
         * @return the y coordinate
         */
        public double y() {
            return this.y;
        }

        /**
         * The death Z coordinate.
         *
         * @return the z coordinate
         */
        public double z() {
            return this.z;
        }

        /**
         * A copy of the corpse's items.
         *
         * @return the items
         */
        public List<ItemStack> items() {
            final List<ItemStack> copies = new ArrayList<>();
            for (final ItemStack item : this.items) {
                copies.add(item.clone());
            }
            return copies;
        }

        /**
         * When the corpse was stored.
         *
         * @return the epoch millisecond
         */
        public long storedAt() {
            return this.storedAt;
        }
    }

    /** A parsed {@code deaths.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Map<UUID, Corpse> corpses;
        private final Map<UUID, Long> bans;

        Candidate(final CommentedConfigurationNode root, final Map<UUID, Corpse> corpses, final Map<UUID, Long> bans) {
            this.root = root;
            this.corpses = corpses;
            this.bans = bans;
        }
    }
}
