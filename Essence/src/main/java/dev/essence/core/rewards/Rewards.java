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
package dev.essence.core.rewards;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The reward store: each player's daily-login streak and vote count, kept in {@code rewards.yml}.
 *
 * <p>The record is written before the money is paid and before anything is said about it. A refused write restores
 * the root node and throws, so a claim is never granted on paper only. The caller pays the money afterwards and calls
 * {@link #revert} when the payment is refused, putting the stored record back to what it was before the claim: an
 * unpaid claim must not cost the player the streak they had.</p>
 *
 * <p>The snapshot is published with one assignment, so a reader that took the previous one never sees a half-updated
 * entry.</p>
 */
public final class Rewards implements IConf {

    public static final String FILE_NAME = "rewards.yml";
    public static final long DEFAULT_DAILY_MONEY_PER_DAY = 100L;
    public static final int DEFAULT_MAX_STREAK_DAYS = 7;
    public static final int DEFAULT_COOLDOWN_HOURS = 24;
    public static final int DEFAULT_GRACE_HOURS = 12;
    public static final long DEFAULT_VOTE_MONEY = 100L;
    public static final int DEFAULT_LEADERBOARD_SIZE = 10;
    private static final long MILLIS_PER_HOUR = TimeUnit.HOURS.toMillis(1L);

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The records being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two claims made at once cannot lose one another. */
    private final Object writeLock = new Object();

    /**
     * Loads the store from {@code rewards.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Rewards(final Essence ess) {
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
     * Parses {@code rewards.yml} into a candidate without touching the records the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the records the plugin serves, with one assignment so a reader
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
                Essence.getWrappedLogger().warning("rewards.yml: '" + key + "' is not a player UUID; that entry is ignored");
                continue;
            }
            final CommentedConfigurationNode node = section.node(key);
            final String name = node.node("name").getString("");
            parsed.put(id, new Entry(id, name == null ? "" : name, Math.max(0L, node.node("last-daily").getLong(0L)),
                    Math.max(0, node.node("streak").getInt(0)), Math.max(0L, node.node("votes").getLong(0L))));
        }
        return new Snapshot(Collections.unmodifiableMap(parsed));
    }

    /**
     * One player's stored record, with zeroes when the player has none yet.
     *
     * @param id the player's UUID
     * @return the entry, never null
     */
    public Entry get(final UUID id) {
        final Entry entry = this.snapshot.get(id);
        return entry == null ? new Entry(id, "", 0L, 0, 0L) : entry;
    }

    /**
     * Grants today's login reward when the cooldown has passed, writing the new streak to {@code rewards.yml}.
     *
     * <p>The record is written here and the money is the caller's to pay: a claim that comes back granted has
     * already moved the streak, so a payment refusal must call {@link #revert} with the claim's previous entry.</p>
     *
     * @param id the player's UUID
     * @param name the player's current name
     * @return the claim, granted or refused with what is left of the cooldown
     * @throws IllegalStateException if {@code rewards.yml} refused the write, naming the player and the refusal
     */
    public DailyClaim claimDaily(final UUID id, final String name) {
        return claimDaily(id, name, BigDecimal.ONE);
    }

    /**
     * Grants today's login reward scaled by a per-player multiplier, writing the new streak to {@code rewards.yml}.
     *
     * @param id the player's UUID
     * @param name the player's current name
     * @param multiplier what scales the payout, from {@link #multiplierFor}
     * @return the claim, granted or refused with what is left of the cooldown
     * @throws IllegalStateException if {@code rewards.yml} refused the write, naming the player and the refusal
     */
    public DailyClaim claimDaily(final UUID id, final String name, final BigDecimal multiplier) {
        if (id == null) {
            return DailyClaim.refused(0L, null);
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Entry existing = current.get(id);
            final long now = System.currentTimeMillis();
            final long cooldown = Math.max(1, cooldownHours()) * MILLIS_PER_HOUR;
            final long grace = Math.max(0, graceHours()) * MILLIS_PER_HOUR;
            if (existing != null && existing.getLastDaily() > 0L && now - existing.getLastDaily() < cooldown) {
                return DailyClaim.refused(cooldown - (now - existing.getLastDaily()), existing);
            }
            final boolean consecutive = existing != null && existing.getLastDaily() > 0L
                    && now - existing.getLastDaily() <= cooldown + grace;
            final int streak = consecutive ? existing.getStreak() + 1 : 1;
            final int counted = Math.min(streak, Math.max(1, maxStreakDays()));
            final BigDecimal base = BigDecimal.valueOf(Math.max(0L, dailyMoneyPerDay())).multiply(BigDecimal.valueOf(counted));
            final BigDecimal amount = scale(base, multiplier);
            final Entry updated = new Entry(id, name == null ? "" : name, now, streak, existing == null ? 0L : existing.getVotes());
            write(updated);
            this.snapshot = current.with(id, updated);
            return DailyClaim.granted(updated, existing, amount);
        }
    }

    /**
     * Credits one vote to a player, writing the new count to {@code rewards.yml}.
     *
     * <p>As with {@link #claimDaily}, the record moves before the money is paid and a refused payment must call
     * {@link #revert} with the vote's previous entry.</p>
     *
     * @param id the player's UUID
     * @param name the player's current name
     * @return the vote, carrying the new count, the money owed and the entry to put back on a refused payment
     * @throws IllegalStateException if {@code rewards.yml} refused the write, naming the player and the refusal
     */
    public VoteReward recordVote(final UUID id, final String name) {
        return recordVote(id, name, BigDecimal.ONE);
    }

    /**
     * Credits one vote to a player and scales its reward by a per-player multiplier.
     *
     * @param id the player's UUID
     * @param name the player's current name
     * @param multiplier what scales the payout, from {@link #multiplierFor}
     * @return the vote, carrying the new count, the money owed and the entry to put back on a refused payment
     * @throws IllegalStateException if {@code rewards.yml} refused the write, naming the player and the refusal
     */
    public VoteReward recordVote(final UUID id, final String name, final BigDecimal multiplier) {
        if (id == null) {
            return new VoteReward(null, null, 0L, BigDecimal.ZERO);
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Entry existing = current.get(id);
            final Entry updated = new Entry(id, name == null ? "" : name, existing == null ? 0L : existing.getLastDaily(),
                    existing == null ? 0 : existing.getStreak(), (existing == null ? 0L : existing.getVotes()) + 1L);
            write(updated);
            this.snapshot = current.with(id, updated);
            return new VoteReward(updated, existing, updated.getVotes(),
                    scale(BigDecimal.valueOf(Math.max(0L, voteMoney())), multiplier));
        }
    }

    /**
     * Puts a player's record back to what it was before a claim or vote whose money could not be paid.
     *
     * @param id the player's UUID
     * @param previous the entry the claim carried, or null when the player had no record
     * @throws IllegalStateException if {@code rewards.yml} refused the write, naming the refusal
     */
    public void revert(final UUID id, final Entry previous) {
        if (id == null) {
            return;
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final CommentedConfigurationNode stored = this.config.getRootNode().copy();
            if (previous == null) {
                this.config.removeProperty("players." + id);
            } else {
                this.config.setProperty("players." + id + ".name", previous.getName());
                this.config.setProperty("players." + id + ".last-daily", previous.getLastDaily());
                this.config.setProperty("players." + id + ".streak", previous.getStreak());
                this.config.setProperty("players." + id + ".votes", previous.getVotes());
            }
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                this.config.getRootNode().from(stored);
                throw new IllegalStateException("rewards.yml refused the write back of " + id + "'s rewards: "
                        + refused.getMessage(), refused);
            }
            this.snapshot = previous == null ? current.without(id) : current.with(id, previous);
        }
    }

    private void write(final Entry entry) {
        final CommentedConfigurationNode stored = this.config.getRootNode().copy();
        final String path = "players." + entry.getUuid();
        this.config.setProperty(path + ".name", entry.getName());
        this.config.setProperty(path + ".last-daily", entry.getLastDaily());
        this.config.setProperty(path + ".streak", entry.getStreak());
        this.config.setProperty(path + ".votes", entry.getVotes());
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.getRootNode().from(stored);
            throw new IllegalStateException("rewards.yml refused the write of " + entry.getName() + "'s rewards: "
                    + refused.getMessage(), refused);
        }
    }

    /**
     * The money paid for the first day of a streak, from {@code rewards.daily.money-per-day}.
     *
     * @return the money per counted day
     */
    public long dailyMoneyPerDay() {
        return config().getLong("rewards.daily.money-per-day", DEFAULT_DAILY_MONEY_PER_DAY);
    }

    /**
     * The most days of a streak that raise the daily reward, from {@code rewards.daily.max-streak-days}.
     *
     * @return the streak cap in days
     */
    public int maxStreakDays() {
        return config().getInt("rewards.daily.max-streak-days", DEFAULT_MAX_STREAK_DAYS);
    }

    /**
     * The hours that must pass between two daily claims, from {@code rewards.daily.cooldown-hours}.
     *
     * @return the cooldown in hours
     */
    public int cooldownHours() {
        return config().getInt("rewards.daily.cooldown-hours", DEFAULT_COOLDOWN_HOURS);
    }

    /**
     * The extra hours after the cooldown that still count as a consecutive day, from
     * {@code rewards.daily.grace-hours}.
     *
     * @return the grace in hours
     */
    public int graceHours() {
        return config().getInt("rewards.daily.grace-hours", DEFAULT_GRACE_HOURS);
    }

    /**
     * The payout a multiplier above one turns a base amount into, rounded to the two decimals a balance holds.
     */
    private static BigDecimal scale(final BigDecimal base, final BigDecimal multiplier) {
        if (multiplier == null || multiplier.compareTo(BigDecimal.ONE) <= 0) {
            return base;
        }
        return base.multiply(multiplier).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * The payout multiplier a player holds, from {@code rewards.multipliers.<name>} and the matching
     * {@code essence.rewards.multiplier.<name>} permission.
     *
     * <p>The highest value the player holds wins, and a player holding none is paid the base amount.</p>
     *
     * @param user the player the payout is for, or null
     * @return the multiplier, one when the player holds nothing
     */
    public BigDecimal multiplierFor(final User user) {
        if (user == null) {
            return BigDecimal.ONE;
        }
        BigDecimal best = BigDecimal.ONE;
        final CommentedConfigurationNode section = config().getSection("rewards.multipliers");
        if (section == null) {
            return best;
        }
        for (final String key : ConfigurateUtil.getKeys(section)) {
            if (!user.isAuthorized("essence.rewards.multiplier." + key)) {
                continue;
            }
            final BigDecimal value = config().getBigDecimal("rewards.multipliers." + key, BigDecimal.ZERO);
            if (value.compareTo(best) > 0) {
                best = value;
            }
        }
        return best;
    }

    /**
     * How long until the player may claim their daily reward again.
     *
     * @param id the player's UUID
     * @return the remaining milliseconds, zero when the claim is available
     */
    public long dailyCooldownRemaining(final UUID id) {
        final Entry entry = this.snapshot.get(id);
        if (entry == null || entry.getLastDaily() <= 0L) {
            return 0L;
        }
        final long cooldown = Math.max(1, cooldownHours()) * MILLIS_PER_HOUR;
        final long elapsed = System.currentTimeMillis() - entry.getLastDaily();
        return elapsed >= cooldown ? 0L : cooldown - elapsed;
    }

    /**
     * The players with at least one vote, most votes first and by name when tied.
     *
     * @param limit how many entries to return at most
     * @return the ranked entries, at most {@code limit}
     */
    public List<Entry> topVotes(final int limit) {
        final List<Entry> ranked = new ArrayList<>();
        for (final Entry entry : this.snapshot.players.values()) {
            if (entry.getVotes() > 0L) {
                ranked.add(entry);
            }
        }
        ranked.sort(new Comparator<Entry>() {
            @Override
            public int compare(final Entry first, final Entry second) {
                final int byVotes = Long.compare(second.getVotes(), first.getVotes());
                return byVotes != 0 ? byVotes : first.getName().compareToIgnoreCase(second.getName());
            }
        });
        return ranked.size() <= limit ? ranked : new ArrayList<>(ranked.subList(0, limit));
    }

    /**
     * How many entries {@code /votes top} lists, from {@code rewards.vote.leaderboard-size}, clamped to 1..100.
     *
     * @return the leaderboard size
     */
    public int voteLeaderboardSize() {
        final int configured = config().getInt("rewards.vote.leaderboard-size", DEFAULT_LEADERBOARD_SIZE);
        if (configured < 1) {
            return 1;
        }
        return Math.min(configured, 100);
    }

    /**
     * The money paid for one vote, from {@code rewards.vote.money}.
     *
     * @return the money per vote
     */
    public long voteMoney() {
        return config().getLong("rewards.vote.money", DEFAULT_VOTE_MONEY);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** One player's reward record at a single moment. */
    public static final class Entry {
        private final UUID uuid;
        private final String name;
        private final long lastDaily;
        private final int streak;
        private final long votes;

        Entry(final UUID uuid, final String name, final long lastDaily, final int streak, final long votes) {
            this.uuid = uuid;
            this.name = name;
            this.lastDaily = lastDaily;
            this.streak = streak;
            this.votes = votes;
        }

        public UUID getUuid() {
            return this.uuid;
        }

        public String getName() {
            return this.name;
        }

        public long getLastDaily() {
            return this.lastDaily;
        }

        public int getStreak() {
            return this.streak;
        }

        public long getVotes() {
            return this.votes;
        }
    }

    /** What {@link #claimDaily} decided: granted, or refused with what is left of the cooldown. */
    public static final class DailyClaim {
        private final boolean granted;
        private final long remainingMillis;
        private final Entry entry;
        private final Entry previous;
        private final BigDecimal amount;

        private DailyClaim(final boolean granted, final long remainingMillis, final Entry entry, final Entry previous,
                final BigDecimal amount) {
            this.granted = granted;
            this.remainingMillis = remainingMillis;
            this.entry = entry;
            this.previous = previous;
            this.amount = amount;
        }

        static DailyClaim granted(final Entry entry, final Entry previous, final BigDecimal amount) {
            return new DailyClaim(true, 0L, entry, previous, amount);
        }

        static DailyClaim refused(final long remainingMillis, final Entry previous) {
            return new DailyClaim(false, remainingMillis, previous, previous, BigDecimal.ZERO);
        }

        public boolean isGranted() {
            return this.granted;
        }

        public long getRemainingMillis() {
            return this.remainingMillis;
        }

        public int getStreak() {
            return this.entry == null ? 0 : this.entry.getStreak();
        }

        public BigDecimal getAmount() {
            return this.amount;
        }

        public Entry getPrevious() {
            return this.previous;
        }
    }

    /** What {@link #recordVote} credited: the new record, the money owed and what to put back on a refusal. */
    public static final class VoteReward {
        private final Entry entry;
        private final Entry previous;
        private final long votes;
        private final BigDecimal amount;

        VoteReward(final Entry entry, final Entry previous, final long votes, final BigDecimal amount) {
            this.entry = entry;
            this.previous = previous;
            this.votes = votes;
            this.amount = amount;
        }

        public long getVotes() {
            return this.votes;
        }

        public BigDecimal getAmount() {
            return this.amount;
        }

        public Entry getPrevious() {
            return this.previous;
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

        Snapshot without(final UUID id) {
            if (!this.players.containsKey(id)) {
                return this;
            }
            final Map<UUID, Entry> updated = new LinkedHashMap<>(this.players);
            updated.remove(id);
            return new Snapshot(Collections.unmodifiableMap(updated));
        }
    }

    /** A parsed {@code rewards.yml} waiting to be applied by a config reload. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }
}
