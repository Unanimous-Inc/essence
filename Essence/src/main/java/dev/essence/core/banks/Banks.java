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
package dev.essence.core.banks;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The bank store: the secondary currencies and every player's wallet, kept in {@code banks.yml}.
 *
 * <p>A wallet is written before the new balance is served. A refused write puts the root node back and throws, so a
 * deposit can hand the primary money back instead of charging for a balance nobody holds.</p>
 *
 * <p>The snapshot is published with one assignment, so a reader that took the previous one never sees a half-updated
 * wallet.</p>
 */
public final class Banks implements IConf {

    public static final String FILE_NAME = "banks.yml";
    public static final int DEFAULT_INTEREST_INTERVAL_MINUTES = 60;
    public static final double DEFAULT_RATE = 1.0D;
    public static final double DEFAULT_STARTING_BALANCE = 0.0D;
    public static final double DEFAULT_INTEREST_PERCENT = 0.0D;
    public static final double DEFAULT_INTEREST_CAP = 0.0D;

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The currencies and wallets being served. A reload builds a whole new set and publishes it in one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two deposits at once cannot lose one another. */
    private final Object writeLock = new Object();
    private BukkitTask interestTask;
    private int scheduledMinutes;
    private boolean active;

    /**
     * Loads the store from {@code banks.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Banks(final Essence ess) {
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
     * Parses {@code banks.yml} into a candidate without touching the wallets the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the currencies and wallets the plugin serves.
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
        final Map<String, Currency> currencies = new LinkedHashMap<>();
        final CommentedConfigurationNode sections = root.node("currencies");
        for (final String key : ConfigurateUtil.getKeys(sections)) {
            final String id = key.toLowerCase(Locale.ENGLISH);
            final CommentedConfigurationNode node = sections.node(key);
            currencies.put(id, new Currency(id, node.node("symbol").getString(""),
                    money(node.node("starting-balance").getDouble(DEFAULT_STARTING_BALANCE)),
                    money(node.node("rate").getDouble(DEFAULT_RATE)),
                    Math.max(0.0D, node.node("interest-percent").getDouble(DEFAULT_INTEREST_PERCENT)),
                    Math.max(0.0D, node.node("interest-cap").getDouble(DEFAULT_INTEREST_CAP))));
        }
        final Map<UUID, Map<String, BigDecimal>> wallets = new LinkedHashMap<>();
        final CommentedConfigurationNode stored = root.node("wallets");
        for (final String key : ConfigurateUtil.getKeys(stored)) {
            final UUID id;
            try {
                id = UUID.fromString(key);
            } catch (final IllegalArgumentException notAUuid) {
                Essence.getWrappedLogger().warning("banks.yml: '" + key + "' is not a player UUID; that wallet is ignored");
                continue;
            }
            final Map<String, BigDecimal> wallet = new LinkedHashMap<>();
            final CommentedConfigurationNode node = stored.node(key);
            for (final String currency : ConfigurateUtil.getKeys(node)) {
                wallet.put(currency.toLowerCase(Locale.ENGLISH), money(node.node(currency).getDouble(0.0D)));
            }
            wallets.put(id, wallet);
        }
        return new Snapshot(currencies, wallets);
    }

    private static BigDecimal money(final double value) {
        return BigDecimal.valueOf(Math.max(0.0D, value)).setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Every currency the bank serves, in the order {@code banks.yml} declares them.
     *
     * @return the currencies, never null
     */
    public List<Currency> currencies() {
        return new ArrayList<>(this.snapshot.currencies.values());
    }

    /**
     * The currency with the given id, case-insensitively.
     *
     * @param id the currency id
     * @return the currency, or null when the bank serves no such currency
     */
    public Currency currency(final String id) {
        return id == null ? null : this.snapshot.currencies.get(id.toLowerCase(Locale.ENGLISH));
    }

    /**
     * A player's balance in one currency, without writing anything.
     *
     * @param player the player's UUID
     * @param currency the currency id
     * @return the balance, the currency's starting balance until the wallet is first written
     */
    public BigDecimal balance(final UUID player, final String currency) {
        final Currency found = currency(currency);
        if (found == null || player == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        final BigDecimal stored = this.snapshot.balanceOf(player, found.getId());
        return stored == null ? found.getStartingBalance() : stored;
    }

    /**
     * Adds to a wallet, writing the new balance to {@code banks.yml} before it is served.
     *
     * @param player the player's UUID
     * @param currency the currency id
     * @param amount what to add
     * @return the wallet as it now stands
     * @throws IllegalStateException if {@code banks.yml} refused the write, naming the refusal
     */
    public BigDecimal credit(final UUID player, final String currency, final BigDecimal amount) {
        final Currency found = currency(currency);
        if (player == null || found == null || amount == null || amount.signum() <= 0) {
            return balance(player, currency);
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final BigDecimal before = balance(player, found.getId());
            final BigDecimal after = before.add(amount).setScale(2, RoundingMode.HALF_UP);
            write(player, found.getId(), after);
            this.snapshot = current.with(player, found.getId(), after);
            return after;
        }
    }

    /**
     * Takes from a wallet, writing the new balance to {@code banks.yml} before it is served.
     *
     * @param player the player's UUID
     * @param currency the currency id
     * @param amount what to take
     * @return the wallet as it now stands
     * @throws IllegalStateException if {@code banks.yml} refused the write, naming the refusal
     */
    public BigDecimal debit(final UUID player, final String currency, final BigDecimal amount) {
        final Currency found = currency(currency);
        if (player == null || found == null || amount == null || amount.signum() <= 0) {
            return balance(player, currency);
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final BigDecimal before = balance(player, found.getId());
            final BigDecimal after = before.subtract(amount).setScale(2, RoundingMode.HALF_UP);
            write(player, found.getId(), after);
            this.snapshot = current.with(player, found.getId(), after);
            return after;
        }
    }

    /**
     * What one interest payout would add to a balance: the currency's percent of the balance, capped by the currency's
     * interest cap when it sets one.
     *
     * @param currency the currency
     * @param balance the balance interest is paid on
     * @return the interest, never negative
     */
    public static BigDecimal interestOn(final Currency currency, final BigDecimal balance) {
        if (currency == null || balance == null || balance.signum() <= 0 || currency.getInterestPercent() <= 0.0D) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        final BigDecimal rate = BigDecimal.valueOf(currency.getInterestPercent())
                .divide(BigDecimal.valueOf(100.0D), 6, RoundingMode.HALF_UP);
        BigDecimal due = balance.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        final BigDecimal cap = BigDecimal.valueOf(currency.getInterestCap());
        if (currency.getInterestCap() > 0.0D && due.compareTo(cap) > 0) {
            due = cap;
        }
        return due;
    }

    /**
     * Pays one round of interest to every wallet that earns any, writing the whole round to {@code banks.yml} before
     * any of it is served.
     *
     * @return how many wallets were credited
     * @throws IllegalStateException if {@code banks.yml} refused the write, naming the refusal
     */
    public int payInterest() {
        if (!interestEnabled()) {
            return 0;
        }
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Map<UUID, Map<String, BigDecimal>> wallets = new LinkedHashMap<>();
            int credited = 0;
            for (final Map.Entry<UUID, Map<String, BigDecimal>> entry : current.wallets.entrySet()) {
                final Map<String, BigDecimal> wallet = new LinkedHashMap<>(entry.getValue());
                for (final Currency currency : current.currencies.values()) {
                    final BigDecimal balance = wallet.get(currency.getId());
                    if (balance == null) {
                        continue;
                    }
                    final BigDecimal due = interestOn(currency, balance);
                    if (due.signum() <= 0) {
                        continue;
                    }
                    wallet.put(currency.getId(), balance.add(due).setScale(2, RoundingMode.HALF_UP));
                    credited++;
                }
                wallets.put(entry.getKey(), wallet);
            }
            if (credited == 0) {
                return 0;
            }
            final CommentedConfigurationNode stored = this.config.getRootNode().copy();
            for (final Map.Entry<UUID, Map<String, BigDecimal>> entry : wallets.entrySet()) {
                for (final Map.Entry<String, BigDecimal> balance : entry.getValue().entrySet()) {
                    this.config.setProperty("wallets." + entry.getKey() + "." + balance.getKey(),
                            balance.getValue().doubleValue());
                }
            }
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                this.config.getRootNode().from(stored);
                throw new IllegalStateException("banks.yml refused the interest write: " + refused.getMessage(), refused);
            }
            this.snapshot = current.withWallets(wallets);
            return credited;
        }
    }

    private void write(final UUID player, final String currency, final BigDecimal after) {
        final CommentedConfigurationNode stored = this.config.getRootNode().copy();
        this.config.setProperty("wallets." + player + "." + currency, after.doubleValue());
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.getRootNode().from(stored);
            throw new IllegalStateException("banks.yml refused the write of " + player + "'s " + currency
                    + " wallet: " + refused.getMessage(), refused);
        }
    }

    /**
     * Whether the interest schedule pays at all, from {@code banks.interest-enabled}.
     *
     * @return true when interest pays while the module is on
     */
    public boolean interestEnabled() {
        return config().getBoolean("banks.interest-enabled", true);
    }

    /**
     * The minutes between two interest payouts, from {@code banks.interest-interval-minutes}; zero turns the schedule
     * off.
     *
     * @return the interval in minutes
     */
    public int interestIntervalMinutes() {
        return config().getInt("banks.interest-interval-minutes", DEFAULT_INTEREST_INTERVAL_MINUTES);
    }

    /**
     * Starts or stops the interest schedule, following the module switch.
     *
     * @param enabled whether the banks module is on
     */
    public void setTaskActive(final boolean enabled) {
        if (this.active == enabled) {
            if (enabled) {
                restartTaskIfIntervalChanged();
            }
            return;
        }
        this.active = enabled;
        if (enabled) {
            startTask();
        } else {
            stopTask();
        }
    }

    /**
     * Restarts the interest payout when a reload changed its cadence. The scheduler was handed the old period when
     * the task started, so a reloaded {@code interest-interval-minutes} cannot reach the running task any other way.
     */
    private void restartTaskIfIntervalChanged() {
        final int minutes = interestIntervalMinutes();
        if (this.interestTask != null && this.scheduledMinutes == minutes) {
            return;
        }
        stopTask();
        if (minutes > 0) {
            startTask();
        }
    }

    /** Stops the interest schedule for plugin shutdown. */
    public void shutdown() {
        this.active = false;
        stopTask();
    }

    private void startTask() {
        final int minutes = interestIntervalMinutes();
        if (minutes <= 0 || this.interestTask != null) {
            return;
        }
        final long ticks = minutes * 60L * 20L;
        this.scheduledMinutes = minutes;
        this.interestTask = this.ess.getServer().getScheduler().runTaskTimer(this.ess, new Runnable() {
            @Override
            public void run() {
                payInterestSafely();
            }
        }, ticks, ticks);
    }

    private void payInterestSafely() {
        try {
            payInterest();
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().warning(refused.getMessage());
        }
    }

    private void stopTask() {
        if (this.interestTask != null) {
            this.interestTask.cancel();
            this.interestTask = null;
        }
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** Every currency and wallet the store serves. */
    private static final class Snapshot {

        private final Map<String, Currency> currencies;
        private final Map<UUID, Map<String, BigDecimal>> wallets;

        private Snapshot(final Map<String, Currency> currencies, final Map<UUID, Map<String, BigDecimal>> wallets) {
            this.currencies = currencies;
            this.wallets = wallets;
        }

        private static Snapshot empty() {
            return new Snapshot(Collections.<String, Currency>emptyMap(),
                    Collections.<UUID, Map<String, BigDecimal>>emptyMap());
        }

        private BigDecimal balanceOf(final UUID player, final String currency) {
            final Map<String, BigDecimal> wallet = this.wallets.get(player);
            return wallet == null ? null : wallet.get(currency);
        }

        private Snapshot with(final UUID player, final String currency, final BigDecimal balance) {
            final Map<UUID, Map<String, BigDecimal>> copy = new LinkedHashMap<>(this.wallets);
            final Map<String, BigDecimal> wallet = new LinkedHashMap<>();
            if (copy.containsKey(player)) {
                wallet.putAll(copy.get(player));
            }
            wallet.put(currency, balance);
            copy.put(player, Collections.unmodifiableMap(wallet));
            return new Snapshot(this.currencies, Collections.unmodifiableMap(copy));
        }

        private Snapshot withWallets(final Map<UUID, Map<String, BigDecimal>> wallets) {
            final Map<UUID, Map<String, BigDecimal>> copy = new LinkedHashMap<>();
            for (final Map.Entry<UUID, Map<String, BigDecimal>> entry : wallets.entrySet()) {
                copy.put(entry.getKey(), Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue())));
            }
            return new Snapshot(this.currencies, Collections.unmodifiableMap(copy));
        }
    }

    /** A parsed {@code banks.yml} that is not yet the store being served. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    /** One secondary currency the bank serves. */
    public static final class Currency {

        private final String id;
        private final String symbol;
        private final BigDecimal startingBalance;
        private final BigDecimal rate;
        private final double interestPercent;
        private final double interestCap;

        private Currency(final String id, final String symbol, final BigDecimal startingBalance, final BigDecimal rate,
                         final double interestPercent, final double interestCap) {
            this.id = id;
            this.symbol = symbol == null ? "" : symbol;
            this.startingBalance = startingBalance;
            this.rate = rate.signum() <= 0 ? BigDecimal.ONE : rate;
            this.interestPercent = interestPercent;
            this.interestCap = interestCap;
        }

        /** @return the currency id as {@code banks.yml} spells it, in lower case */
        public String getId() {
            return this.id;
        }

        /** @return the symbol shown before an amount */
        public String getSymbol() {
            return this.symbol;
        }

        /** @return what a wallet starts with before it is first written */
        public BigDecimal getStartingBalance() {
            return this.startingBalance;
        }

        /** @return how much of the primary money one unit of this currency costs */
        public BigDecimal getRate() {
            return this.rate;
        }

        /** @return the percent of a balance one interest payout adds */
        public double getInterestPercent() {
            return this.interestPercent;
        }

        /** @return the most one interest payout adds, or zero when the currency sets no cap */
        public double getInterestCap() {
            return this.interestCap;
        }
    }
}
