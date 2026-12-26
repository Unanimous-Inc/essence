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
package dev.essence.core.stats;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * The player statistics store: kills, deaths, playtime and blocks mined, kept in {@code stats.yml}.
 *
 * <p>Each counter is written to the file before it is served: a refused write puts the root node back and throws,
 * so a read never reports a number the file does not hold. The snapshot is published with one assignment, so a
 * reader that took the previous one never sees a half-updated entry.</p>
 *
 * <p>Playtime is credited from a session start per online player: when the player leaves, on every flush of the
 * repeating task and once more when the plugin shuts down. A server that stops mid-session therefore loses no more
 * than the seconds since the last flush rather than the whole session.</p>
 */
public final class Stats implements IConf {

    public static final String FILE_NAME = "stats.yml";
    public static final int DEFAULT_LEADERBOARD_SIZE = 10;
    public static final int DEFAULT_PLAYTIME_FLUSH_SECONDS = 300;

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The statistics being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two counters bumped at once cannot lose one another. */
    private final Object writeLock = new Object();
    /** When each online player's current session began, in epoch milliseconds. */
    private final Map<UUID, Long> sessionStart = new ConcurrentHashMap<>();
    private transient BukkitTask playtimeTask;

    /**
     * Loads the store from {@code stats.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Stats(final Essence ess) {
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
     * Parses {@code stats.yml} into a candidate without touching the statistics the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the statistics the plugin serves, with one assignment so a reader
     * that took the previous set never sees a half-built one.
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

    private static Snapshot build(final CommentedConfigurationNode root) {
        final Map<UUID, Entry> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("players");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final UUID id;
            try {
                id = UUID.fromString(key);
            } catch (final IllegalArgumentException notAUuid) {
                Essence.getWrappedLogger().warning("stats.yml: '" + key + "' is not a player UUID; that entry is ignored");
                continue;
            }
            final CommentedConfigurationNode node = section.node(key);
            final String name = node.node("name").getString("");
            parsed.put(id, new Entry(id, name == null ? "" : name, count(node, "kills"), count(node, "deaths"),
                    count(node, "playtime-seconds"), count(node, "blocks-mined")));
        }
        return new Snapshot(Collections.unmodifiableMap(parsed));
    }

    private static long count(final CommentedConfigurationNode node, final String key) {
        final long value = node.node(key).getLong(0L);
        return value < 0L ? 0L : value;
    }

    /**
     * Records one kill for the killer.
     *
     * @param killer the killer's UUID
     * @param name the killer's current name
     */
    public void recordKill(final UUID killer, final String name) {
        bump(killer, name, Metric.KILLS, 1L);
    }

    /**
     * Records one death for the victim.
     *
     * @param victim the victim's UUID
     * @param name the victim's current name
     */
    public void recordDeath(final UUID victim, final String name) {
        bump(victim, name, Metric.DEATHS, 1L);
    }

    /**
     * Records one block broken by the player.
     *
     * @param miner the player's UUID
     * @param name the player's current name
     */
    public void recordBlockMined(final UUID miner, final String name) {
        bump(miner, name, Metric.BLOCKS_MINED, 1L);
    }

    /**
     * Records time played by the player, in whole seconds already elapsed.
     *
     * @param player the player's UUID
     * @param name the player's current name
     * @param seconds how many seconds to add; zero and below are ignored
     */
    public void recordPlaytime(final UUID player, final String name, final long seconds) {
        bump(player, name, Metric.PLAYTIME, seconds);
    }

    /**
     * Adds to one counter and publishes the result only after the file has taken the write.
     *
     * @param id the player's UUID
     * @param name the player's current name, used to refresh the stored one
     * @param metric which counter moves
     * @param amount how much to add
     * @throws IllegalStateException if {@code stats.yml} refused the write, naming the player and the refusal
     */
    private void bump(final UUID id, final String name, final Metric metric, final long amount) {
        if (id == null || amount <= 0L || !this.tracks(metric)) {
            return;
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Entry existing = current.get(id);
            final Entry base = existing == null
                    ? new Entry(id, name == null ? "" : name, 0L, 0L, 0L, 0L)
                    : existing.renamed(name);
            final Entry updated = base.bumped(metric, amount);

            final CommentedConfigurationNode stored = this.config.getRootNode().copy();
            final String path = "players." + id;
            this.config.setProperty(path + ".name", updated.getName());
            this.config.setProperty(path + ".kills", updated.getKills());
            this.config.setProperty(path + ".deaths", updated.getDeaths());
            this.config.setProperty(path + ".playtime-seconds", updated.getPlaytimeSeconds());
            this.config.setProperty(path + ".blocks-mined", updated.getBlocksMined());
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                this.config.getRootNode().from(stored);
                throw new IllegalStateException("stats.yml refused the write of " + updated.getName()
                        + "'s statistics: " + refused.getMessage(), refused);
            }
            this.snapshot = current.with(id, updated);
        }
    }

    /**
     * One player's stored counters, with zeroes when the player has none yet.
     *
     * @param id the player's UUID
     * @return the entry, never null
     */
    public Entry get(final UUID id) {
        final Entry entry = this.snapshot.get(id);
        return entry == null ? new Entry(id, "", 0L, 0L, 0L, 0L) : entry;
    }

    /**
     * The players with a positive count for a metric, highest first and by name when tied.
     *
     * @param metric which counter to rank by
     * @param limit how many entries to return at most
     * @return the ranked entries, at most {@code limit}
     */
    public List<Entry> top(final Metric metric, final int limit) {
        final List<Entry> ranked = new ArrayList<>();
        for (final Entry entry : this.snapshot.players.values()) {
            if (entry.value(metric) > 0L) {
                ranked.add(entry);
            }
        }
        ranked.sort(new Comparator<Entry>() {
            @Override
            public int compare(final Entry first, final Entry second) {
                final int byValue = Long.compare(second.value(metric), first.value(metric));
                return byValue != 0 ? byValue : first.getName().compareToIgnoreCase(second.getName());
            }
        });
        return ranked.size() <= limit ? ranked : new ArrayList<>(ranked.subList(0, limit));
    }

    /**
     * How many entries a leaderboard lists, from {@code stats.leaderboard-size}, clamped to 1..100.
     *
     * @return the leaderboard size
     */
    public int getLeaderboardSize() {
        final int configured = config().getInt("stats.leaderboard-size", DEFAULT_LEADERBOARD_SIZE);
        if (configured < 1) {
            return 1;
        }
        return Math.min(configured, 100);
    }

    /**
     * Starts the playtime session of a player who joined.
     *
     * @param id the player's UUID
     */
    public void beginSession(final UUID id) {
        if (id != null) {
            this.sessionStart.put(id, System.currentTimeMillis());
        }
    }

    /**
     * Credits and ends the playtime session of a player who left.
     *
     * @param id the player's UUID
     * @param name the player's current name
     */
    public void endSession(final UUID id, final String name) {
        if (id == null) {
            return;
        }
        final Long started = this.sessionStart.remove(id);
        if (started != null) {
            this.credit(id, name, (System.currentTimeMillis() - started.longValue()) / 1000L);
        }
    }

    /**
     * Credits the part-session of every online player and restarts their mark at now.
     */
    public void creditSessions() {
        final long now = System.currentTimeMillis();
        for (final UUID id : new ArrayList<>(this.sessionStart.keySet())) {
            final Player online = this.ess.getServer().getPlayer(id);
            if (online == null) {
                this.sessionStart.remove(id);
                continue;
            }
            final Long started = this.sessionStart.get(id);
            if (started == null) {
                continue;
            }
            final long seconds = (now - started.longValue()) / 1000L;
            if (seconds <= 0L) {
                continue;
            }
            this.sessionStart.put(id, now);
            this.credit(id, online.getName(), seconds);
        }
    }

    private void credit(final UUID id, final String name, final long seconds) {
        if (seconds <= 0L) {
            return;
        }
        try {
            this.recordPlaytime(id, name, seconds);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().log(Level.WARNING, refused.getMessage(), refused);
        }
    }

    /**
     * Starts or stops the playtime flush task for the {@code modules.stats.enabled} switch.
     *
     * @param active whether the module is on
     */
    public void setTaskActive(final boolean active) {
        this.stopTask();
        if (!active) {
            return;
        }
        final int seconds = config().getInt("stats.playtime-flush-seconds", DEFAULT_PLAYTIME_FLUSH_SECONDS);
        final long interval = Math.max(1, seconds) * 20L;
        this.playtimeTask = this.ess.getScheduler().runTaskTimer(this.ess, new Runnable() {
            @Override
            public void run() {
                creditSessions();
            }
        }, interval, interval);
    }

    /**
     * Stops the flush task and credits the part-session of every online player, so a shutdown loses no playtime.
     */
    public void shutdown() {
        this.stopTask();
        this.creditSessions();
    }

    private void stopTask() {
        if (this.playtimeTask != null) {
            this.playtimeTask.cancel();
            this.playtimeTask = null;
        }
    }

    private boolean tracks(final Metric metric) {
        return config().getBoolean("stats.track." + metric.key(), true);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** The counters the store keeps, and the name each is configured and displayed under. */
    public enum Metric {
        KILLS("kills"),
        DEATHS("deaths"),
        PLAYTIME("playtime"),
        BLOCKS_MINED("blocks-mined");

        private final String key;

        Metric(final String key) {
            this.key = key;
        }

        /**
         * The name the metric is configured and typed under.
         *
         * @return the key
         */
        public String key() {
            return this.key;
        }

        /**
         * The metric a typed name or config key holds.
         *
         * @param raw the name as typed
         * @return the metric, or null when the name names none
         */
        public static Metric parse(final String raw) {
            if (raw == null) {
                return null;
            }
            for (final Metric metric : values()) {
                if (metric.key.equalsIgnoreCase(raw)) {
                    return metric;
                }
            }
            return null;
        }
    }

    /** One player's counters at a single moment. */
    public static final class Entry {
        private final UUID uuid;
        private final String name;
        private final long kills;
        private final long deaths;
        private final long playtimeSeconds;
        private final long blocksMined;

        Entry(final UUID uuid, final String name, final long kills, final long deaths, final long playtimeSeconds,
                final long blocksMined) {
            this.uuid = uuid;
            this.name = name;
            this.kills = kills;
            this.deaths = deaths;
            this.playtimeSeconds = playtimeSeconds;
            this.blocksMined = blocksMined;
        }

        public UUID getUuid() {
            return this.uuid;
        }

        public String getName() {
            return this.name;
        }

        public long getKills() {
            return this.kills;
        }

        public long getDeaths() {
            return this.deaths;
        }

        public long getPlaytimeSeconds() {
            return this.playtimeSeconds;
        }

        public long getBlocksMined() {
            return this.blocksMined;
        }

        /**
         * The value of one counter on this entry.
         *
         * @param metric which counter to read
         * @return the count
         */
        public long value(final Metric metric) {
            switch (metric) {
                case KILLS:
                    return this.kills;
                case DEATHS:
                    return this.deaths;
                case PLAYTIME:
                    return this.playtimeSeconds;
                case BLOCKS_MINED:
                    return this.blocksMined;
                default:
                    return 0L;
            }
        }

        private Entry renamed(final String newName) {
            if (newName == null || newName.isEmpty() || newName.equals(this.name)) {
                return this;
            }
            return new Entry(this.uuid, newName, this.kills, this.deaths, this.playtimeSeconds, this.blocksMined);
        }

        private Entry bumped(final Metric metric, final long amount) {
            switch (metric) {
                case KILLS:
                    return new Entry(this.uuid, this.name, this.kills + amount, this.deaths, this.playtimeSeconds,
                            this.blocksMined);
                case DEATHS:
                    return new Entry(this.uuid, this.name, this.kills, this.deaths + amount, this.playtimeSeconds,
                            this.blocksMined);
                case PLAYTIME:
                    return new Entry(this.uuid, this.name, this.kills, this.deaths, this.playtimeSeconds + amount,
                            this.blocksMined);
                case BLOCKS_MINED:
                    return new Entry(this.uuid, this.name, this.kills, this.deaths, this.playtimeSeconds,
                            this.blocksMined + amount);
                default:
                    return this;
            }
        }
    }

    private static final class Snapshot {
        private final Map<UUID, Entry> players;

        private Snapshot(final Map<UUID, Entry> players) {
            this.players = players;
        }

        static Snapshot empty() {
            return new Snapshot(Collections.<UUID, Entry>emptyMap());
        }

        Entry get(final UUID id) {
            return id == null ? null : this.players.get(id);
        }

        Snapshot with(final UUID id, final Entry entry) {
            final Map<UUID, Entry> updated = new LinkedHashMap<>(this.players);
            updated.put(id, entry);
            return new Snapshot(Collections.unmodifiableMap(updated));
        }
    }

    /** A parsed {@code stats.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
