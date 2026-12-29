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
package dev.essence.core;

import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.legacy.api.IEssence;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;

/**
 * Persistent storage for the money placed on players' heads, saved in bounties.yml.
 * The pool is held by the plugin: it is taken from whoever places a bounty and paid
 * to whoever kills the target.
 */
public final class Bounties implements dev.essence.core.IConf {

    private final EssenceConfiguration config;
    /** The pools being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two payouts made at once cannot lose one another. */
    private final Object writeLock = new Object();

    public Bounties(final IEssence ess) {
        this(new File(ess.getDataFolder(), "bounties.yml"));
    }

    Bounties(final File file) {
        this.config = new EssenceConfiguration(file);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * The live configuration the bounty pools are served from.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    /**
     * Parses {@code bounties.yml} into a candidate without touching the pools the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the pools the plugin serves, with one assignment so a reader that
     * took the previous set never sees a half-built one.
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
        final Map<String, Entry> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("bounties");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final BigDecimal total = total(section.node(key));
            if (total.compareTo(BigDecimal.ZERO) > 0) {
                parsed.put(key.toLowerCase(Locale.ENGLISH), new Entry(key, total));
            }
        }
        return new Snapshot(Collections.unmodifiableMap(parsed));
    }

    /** The pool one entry declares, read the way {@link EssenceConfiguration#getBigDecimal} reads it. */
    private static BigDecimal total(final CommentedConfigurationNode entry) {
        try {
            final BigDecimal total = entry.node("total").get(BigDecimal.class);
            return total == null ? BigDecimal.ZERO : total;
        } catch (final SerializationException notANumber) {
            Essence.getWrappedLogger().warning(notANumber.getMessage());
            return BigDecimal.ZERO;
        }
    }

    /**
     * Adds to the pool on a player.
     *
     * <p>The file is written before the new total is served, which is the order {@link #claim} and the jail store
     * keep and this method did not: the snapshot was published and the write that should have made it true was
     * handed to a queue that only logs a refusal, so a disk that refused the write left a pool the plugin served and
     * a sender who had already paid for it, with nothing in {@code bounties.yml} to be paid out of after the next
     * start. A refused write puts the section back and throws, so the caller keeps its money.</p>
     *
     * @return the new total
     * @throws IllegalStateException if the pool could not be written, naming the file's refusal
     */
    public BigDecimal add(final String target, final BigDecimal amount) {
        if (target == null || target.isEmpty() || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return get(target);
        }
        final String key = target.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Entry existing = current.bounties.get(key);
            final BigDecimal total = existing == null ? amount : existing.getTotal().add(amount);

            final CommentedConfigurationNode pools = this.config.getSection("bounties");
            final CommentedConfigurationNode stored = pools == null ? null : pools.copy();
            this.config.setProperty("bounties." + key + ".total", total);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                if (pools != null && stored != null) {
                    pools.from(stored);
                }
                throw new IllegalStateException("bounties.yml refused the write of the pool on "
                        + (existing == null ? target : existing.getTarget()) + ": " + refused.getMessage(), refused);
            }

            this.snapshot = current.with(key, new Entry(existing == null ? target : existing.getTarget(), total));
            return total;
        }
    }

    /** The pool on a player, or zero. */
    public BigDecimal get(final String target) {
        if (target == null) {
            return BigDecimal.ZERO;
        }
        final Entry entry = this.snapshot.bounties.get(target.toLowerCase(Locale.ENGLISH));
        return entry == null ? BigDecimal.ZERO : entry.getTotal();
    }

    /**
     * Removes the pool on a player and hands it to the caller.
     *
     * <p>The configured key is matched case-insensitively: a hand-edited {@code bounties.yml} may spell the player
     * {@code Steve:}, and the config path walk is case-sensitive, so removing a lowercased path would resolve to a
     * virtual node, remove nothing and let the save write the pool back — which a restart pays out again.</p>
     *
     * <p>The file is written before the pool stops being served, which is the order {@link #add} and the jail store
     * keep and this method did not: the pool left the snapshot and the write that should have made that true was
     * handed to a queue that only logs a refusal, so a disk that refused the write paid the pool out and left
     * {@code bounties.yml} still naming it for the next start to pay again. The write is made on this thread; a
     * refused one puts the node back and answers null, which is the same answer a player with no bounty gets, so the
     * caller has nothing to hand over.</p>
     *
     * @return the pool that was there, or null when the player had no bounty or it could not be cleared
     */
    public BigDecimal claim(final String target) {
        if (target == null) {
            return null;
        }
        final String key = target.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Entry entry = current.bounties.get(key);
            if (entry == null) {
                return null;
            }

            final CommentedConfigurationNode pool = configuredPool(key);
            if (pool == null) {
                return null;
            }
            final CommentedConfigurationNode stored = pool.copy();
            clearConfiguredPool(pool, key);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                pool.from(stored);
                Essence.getWrappedLogger().log(Level.WARNING, "Could not take the bounty on " + entry.getTarget()
                        + " out of bounties.yml, so it is still held and was not paid: " + refused.getMessage(), refused);
                return null;
            }

            this.snapshot = current.without(key);
            return entry.getTotal();
        }
    }

    /**
     * The node a pool is configured under, matched case-insensitively against the keys the file spells.
     *
     * @param key the lowercased player name
     * @return the node holding that pool, or null when the config holds none
     */
    private CommentedConfigurationNode configuredPool(final String key) {
        final CommentedConfigurationNode pools = this.config.getSection("bounties");
        if (pools == null || !pools.isMap()) {
            return null;
        }
        for (final Object configuredKey : pools.childrenMap().keySet()) {
            if (String.valueOf(configuredKey).equalsIgnoreCase(key)) {
                return pools.node(configuredKey);
            }
        }
        return null;
    }

    private static void clearConfiguredPool(final CommentedConfigurationNode pool, final String key) {
        try {
            pool.set(null);
        } catch (final SerializationException ex) {
            Essence.getWrappedLogger().log(Level.SEVERE, ex.getMessage(), ex);
            throw new IllegalStateException("cannot remove the bounty on " + key + " from the config", ex);
        }
    }

    /** Every pool, richest first. */
    public List<Entry> top() {
        final List<Entry> entries = new ArrayList<>(this.snapshot.bounties.values());
        entries.sort(new Comparator<Entry>() {
            @Override
            public int compare(final Entry left, final Entry right) {
                return right.getTotal().compareTo(left.getTotal());
            }
        });
        return Collections.unmodifiableList(entries);
    }

    /** One immutable set of pools, built whole and published with a single assignment. */
    private static final class Snapshot {
        private static final Snapshot EMPTY = new Snapshot(Collections.<String, Entry>emptyMap());
        private final Map<String, Entry> bounties;

        private Snapshot(final Map<String, Entry> bounties) {
            this.bounties = bounties;
        }

        private static Snapshot empty() {
            return EMPTY;
        }

        private Snapshot with(final String key, final Entry entry) {
            final Map<String, Entry> next = new LinkedHashMap<>(this.bounties);
            next.put(key, entry);
            return new Snapshot(Collections.unmodifiableMap(next));
        }

        private Snapshot without(final String key) {
            final Map<String, Entry> next = new LinkedHashMap<>(this.bounties);
            next.remove(key);
            return new Snapshot(Collections.unmodifiableMap(next));
        }
    }

    /** A parsed {@code bounties.yml} and the pools it holds, waiting for the tick that swaps it in. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    /** A single pool. */
    public static final class Entry {
        private final String target;
        private final BigDecimal total;

        private Entry(final String target, final BigDecimal total) {
            this.target = target;
            this.total = total;
        }

        public String getTarget() {
            return target;
        }

        public BigDecimal getTotal() {
            return total;
        }
    }
}
