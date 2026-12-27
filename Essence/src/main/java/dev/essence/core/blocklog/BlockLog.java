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

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The block-change log: place and break entries kept in {@code blocklog.yml}, capped by config and rebuilt on reload.
 *
 * <p>Every entry is written before it is served: a refused write puts the previous list back and throws, so a lookup
 * or a rollback never reads a change the file does not hold. The list is published with one assignment, so a reader
 * that took the previous one never sees a half-appended list.</p>
 */
public final class BlockLog implements IConf {

    public static final String FILE_NAME = "blocklog.yml";
    public static final int DEFAULT_MAX_ENTRIES = 10000;
    public static final int DEFAULT_RETENTION_HOURS = 168;
    public static final int DEFAULT_LOOKUP_LIMIT = 20;
    public static final int DEFAULT_CONFIRM_SECONDS = 60;
    private static final long MILLIS_PER_HOUR = 3600_000L;
    private static final long MILLIS_PER_MINUTE = 60_000L;

    private final Essence ess;
    private final EssenceConfiguration config;
    /** Entries oldest first, as the file holds them. */
    private volatile List<BlockEntry> snapshot = Collections.emptyList();
    private volatile Map<UUID, PendingRollback> pending = new ConcurrentHashMap<>();
    private final Object writeLock = new Object();

    /**
     * Loads the log from {@code blocklog.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public BlockLog(final Essence ess) {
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
     * Parses {@code blocklog.yml} into a candidate without replacing the log being served.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the entries the plugin serves.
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

    private static List<BlockEntry> build(final CommentedConfigurationNode root) {
        final List<BlockEntry> parsed = new ArrayList<>();
        for (final CommentedConfigurationNode node : root.node("entries").childrenList()) {
            final BlockEntry.Action action;
            try {
                action = BlockEntry.Action.valueOf(node.node("action").getString("").toUpperCase(Locale.ENGLISH));
            } catch (final IllegalArgumentException notAnAction) {
                Essence.getWrappedLogger().warning("blocklog.yml: entry has an unknown action '"
                        + node.node("action").getString("") + "'; that entry is ignored");
                continue;
            }
            final UUID player;
            try {
                player = UUID.fromString(node.node("player").getString(""));
            } catch (final IllegalArgumentException notAUuid) {
                Essence.getWrappedLogger().warning("blocklog.yml: entry has no valid player UUID; that entry is ignored");
                continue;
            }
            final String block = node.node("block").getString("");
            final String world = node.node("world").getString("");
            if (block == null || block.isEmpty() || world == null || world.isEmpty()) {
                Essence.getWrappedLogger().warning("blocklog.yml: entry has no block or world; that entry is ignored");
                continue;
            }
            parsed.add(new BlockEntry(node.node("time").getLong(0L), player, node.node("player-name").getString(""),
                    action, block, world, node.node("x").getInt(0), node.node("y").getInt(0),
                    node.node("z").getInt(0)));
        }
        return Collections.unmodifiableList(parsed);
    }

    /** Every stored entry, oldest first. */
    public List<BlockEntry> entries() {
        return this.snapshot;
    }

    /**
     * Records one block change, writing it before the log serves it.
     *
     * <p>Entries past {@code blocklog.max-entries} or older than {@code blocklog.retention-hours} are dropped in the
     * same write, so the file and the served list always agree.</p>
     *
     * @param player the player who changed the block
     * @param playerName the player's current name
     * @param action whether the block was placed or broken
     * @param block the block type's name
     * @param location the block's location
     * @return true when the entry was stored
     * @throws IllegalStateException when {@code blocklog.yml} refuses the write
     */
    public boolean log(final UUID player, final String playerName, final BlockEntry.Action action, final String block,
            final Location location) {
        if (player == null || action == null || block == null || location == null || location.getWorld() == null) {
            return false;
        }
        synchronized (this.writeLock) {
            final List<BlockEntry> next = new ArrayList<>(this.snapshot);
            next.add(new BlockEntry(System.currentTimeMillis(), player, playerName, action, block,
                    location.getWorld().getName(), location.getBlockX(), location.getBlockY(),
                    location.getBlockZ()));
            final List<BlockEntry> trimmed = trim(next);
            write(trimmed);
            this.snapshot = Collections.unmodifiableList(trimmed);
            return true;
        }
    }

    private List<BlockEntry> trim(final List<BlockEntry> entries) {
        final long cutoff = System.currentTimeMillis() - Math.max(1, retentionHours()) * MILLIS_PER_HOUR;
        final List<BlockEntry> kept = new ArrayList<>();
        for (final BlockEntry entry : entries) {
            if (entry.getTime() >= cutoff) {
                kept.add(entry);
            }
        }
        final int max = Math.max(1, maxEntries());
        if (kept.size() > max) {
            return new ArrayList<>(kept.subList(kept.size() - max, kept.size()));
        }
        return kept;
    }

    private void write(final List<BlockEntry> entries) {
        final CommentedConfigurationNode stored = this.config.getRootNode().copy();
        try {
            final CommentedConfigurationNode list = this.config.getRootNode().node("entries");
            list.set(null);
            for (final BlockEntry entry : entries) {
                final CommentedConfigurationNode node = list.appendListNode();
                node.node("time").set(entry.getTime());
                node.node("player").set(entry.getPlayer().toString());
                node.node("player-name").set(entry.getPlayerName());
                node.node("action").set(entry.getAction().name());
                node.node("block").set(entry.getBlock());
                node.node("world").set(entry.getWorld());
                node.node("x").set(entry.getX());
                node.node("y").set(entry.getY());
                node.node("z").set(entry.getZ());
            }
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.getRootNode().from(stored);
            throw new IllegalStateException("blocklog.yml refused the write: " + refused.getMessage(), refused);
        }
    }

    /**
     * The newest entries, optionally filtered to one player.
     *
     * @param playerName a player name or UUID, or null for every player
     * @param limit the most entries to return, newest first
     * @return the matching entries, newest first
     */
    public List<BlockEntry> lookup(final String playerName, final int limit) {
        final List<BlockEntry> matches = new ArrayList<>();
        final List<BlockEntry> current = this.snapshot;
        for (int i = current.size() - 1; i >= 0 && matches.size() < Math.max(1, limit); i--) {
            final BlockEntry entry = current.get(i);
            if (playerName == null || matchesPlayer(entry, playerName)) {
                matches.add(entry);
            }
        }
        return matches;
    }

    private static boolean matchesPlayer(final BlockEntry entry, final String playerName) {
        if (entry.getPlayerName().equalsIgnoreCase(playerName)) {
            return true;
        }
        try {
            return entry.getPlayer().equals(UUID.fromString(playerName));
        } catch (final IllegalArgumentException notAUuid) {
            return false;
        }
    }

    /**
     * Prepares a rollback preview for a player's changes in the last minutes, remembering it for confirmation.
     *
     * @param requester who will confirm the rollback
     * @param targetName the player whose changes are reverted, by name or UUID
     * @param minutes how far back to look, greater than zero
     * @return the pending rollback, or null when there is nothing to revert
     */
    public PendingRollback prepareRollback(final UUID requester, final String targetName, final long minutes) {
        final long since = System.currentTimeMillis() - Math.max(1L, minutes) * MILLIS_PER_MINUTE;
        final List<BlockEntry> matching = new ArrayList<>();
        for (final BlockEntry entry : this.snapshot) {
            if (entry.getTime() >= since && matchesPlayer(entry, targetName)) {
                matching.add(entry);
            }
        }
        if (matching.isEmpty()) {
            return null;
        }
        final PendingRollback plan = new PendingRollback(requester, targetName, minutes,
                Collections.unmodifiableList(matching),
                System.currentTimeMillis() + Math.max(1, confirmSeconds()) * 1000L);
        this.pending.put(requester, plan);
        return plan;
    }

    /**
     * Takes the pending rollback for a requester, removing it whether or not it has expired.
     *
     * @param requester who previewed the rollback
     * @return the pending rollback, or null when there is none
     */
    public PendingRollback takePending(final UUID requester) {
        return requester == null ? null : this.pending.remove(requester);
    }

    /**
     * Forgets a requester's pending rollback.
     *
     * @param requester who previewed the rollback
     * @return true when a rollback was waiting
     */
    public boolean cancelPending(final UUID requester) {
        return requester != null && this.pending.remove(requester) != null;
    }

    /**
     * Applies a confirmed rollback: broken blocks are put back and placed blocks are cleared when they still hold
     * the logged block.
     *
     * @param plan the confirmed rollback
     * @return what the rollback changed
     */
    public RollbackResult apply(final PendingRollback plan) {
        int restored = 0;
        int removed = 0;
        int skipped = 0;
        for (final BlockEntry entry : plan.entries) {
            final World world = Bukkit.getWorld(entry.getWorld());
            final Material material = Material.matchMaterial(entry.getBlock());
            if (world == null || material == null) {
                skipped++;
                continue;
            }
            final Block block = world.getBlockAt(entry.getX(), entry.getY(), entry.getZ());
            if (entry.isBreak()) {
                block.setType(material);
                restored++;
            } else if (block.getType() == material) {
                block.setType(Material.AIR);
                removed++;
            } else {
                skipped++;
            }
        }
        return new RollbackResult(restored, removed, skipped);
    }

    /**
     * The most entries the log keeps, from {@code blocklog.max-entries}.
     *
     * @return the cap, at least 1
     */
    public int maxEntries() {
        return Math.max(1, config().getInt("blocklog.max-entries", DEFAULT_MAX_ENTRIES));
    }

    /**
     * The hours an entry is kept, from {@code blocklog.retention-hours}.
     *
     * @return the retention, at least 1
     */
    public int retentionHours() {
        return Math.max(1, config().getInt("blocklog.retention-hours", DEFAULT_RETENTION_HOURS));
    }

    /**
     * The most entries a lookup prints, from {@code blocklog.lookup-limit}.
     *
     * @return the lookup limit, at least 1
     */
    public int lookupLimit() {
        return Math.max(1, config().getInt("blocklog.lookup-limit", DEFAULT_LOOKUP_LIMIT));
    }

    /**
     * The seconds a rollback preview waits for confirmation, from {@code blocklog.confirm-seconds}.
     *
     * @return the confirmation window, at least 1
     */
    public int confirmSeconds() {
        return Math.max(1, config().getInt("blocklog.confirm-seconds", DEFAULT_CONFIRM_SECONDS));
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** A prepared rollback waiting for its confirmation. */
    public static final class PendingRollback {
        private final UUID requester;
        private final String targetName;
        private final long minutes;
        private final List<BlockEntry> entries;
        private final long expiresAt;

        PendingRollback(final UUID requester, final String targetName, final long minutes,
                final List<BlockEntry> entries, final long expiresAt) {
            this.requester = requester;
            this.targetName = targetName;
            this.minutes = minutes;
            this.entries = entries;
            this.expiresAt = expiresAt;
        }

        public UUID getRequester() {
            return this.requester;
        }

        public String getTargetName() {
            return this.targetName;
        }

        public long getMinutes() {
            return this.minutes;
        }

        public List<BlockEntry> getEntries() {
            return this.entries;
        }

        public long getExpiresAt() {
            return this.expiresAt;
        }

        public boolean isExpired(final long now) {
            return now > this.expiresAt;
        }

        public int breaks() {
            int count = 0;
            for (final BlockEntry entry : this.entries) {
                if (entry.isBreak()) {
                    count++;
                }
            }
            return count;
        }

        public int places() {
            return this.entries.size() - breaks();
        }
    }

    /** How many blocks a confirmed rollback restored, removed and skipped. */
    public static final class RollbackResult {
        private final int restored;
        private final int removed;
        private final int skipped;

        RollbackResult(final int restored, final int removed, final int skipped) {
            this.restored = restored;
            this.removed = removed;
            this.skipped = skipped;
        }

        public int getRestored() {
            return this.restored;
        }

        public int getRemoved() {
            return this.removed;
        }

        public int getSkipped() {
            return this.skipped;
        }
    }

    /** A parsed {@code blocklog.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final List<BlockEntry> snapshot;

        Candidate(final CommentedConfigurationNode root, final List<BlockEntry> snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
