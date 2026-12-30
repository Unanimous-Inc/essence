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
package dev.essence.core.taxing;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The scheduled tax and payout run: a percent or flat tax on every stored balance above an exemption, capped, and a
 * payout to every player or only the online ones, on an interval from {@code taxing.interval-seconds}.
 *
 * <p>The whole plan is computed on the calling thread before anything is written, then recorded in
 * {@code taxing.yml} before a single coin moves: a refused write leaves every balance and the file as they were. The
 * snapshot of accounts is iterated once, so one run taxes a player exactly once whether they are online or offline.</p>
 */
public final class Taxing implements IConf {

    public static final String FILE_NAME = "taxing.yml";
    public static final long DEFAULT_INTERVAL_SECONDS = 3600L;
    public static final double DEFAULT_TAX_PERCENT = 0.0D;
    public static final double DEFAULT_TAX_FLAT = 0.0D;
    public static final double DEFAULT_TAX_CAP = 1000.0D;
    public static final double DEFAULT_TAX_EXEMPT_BELOW = 0.0D;
    public static final double DEFAULT_PAYOUT_AMOUNT = 0.0D;

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100L);

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Run lastRun;
    private volatile long nextRunAt;
    private BukkitTask task;
    private long scheduledSeconds;
    private final Object runLock = new Object();

    /**
     * Loads the last run from {@code taxing.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Taxing(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/" + FILE_NAME);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.lastRun = readLastRun(this.config.getRootNode());
    }

    /**
     * Parses {@code taxing.yml} into a candidate without touching the last run the plugin serves.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, readLastRun(root));
    }

    /**
     * Makes a candidate this store already parsed the last run the plugin serves.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.lastRun = candidate.lastRun;
        return counts;
    }

    /**
     * The live configuration tree this store serves, for the read-only config browser.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    private static Run readLastRun(final CommentedConfigurationNode root) {
        final CommentedConfigurationNode section = root.node("last-run");
        if (section.empty() || section.node("at").getLong(0L) <= 0L) {
            return null;
        }
        return new Run(section.node("at").getLong(0L), Math.max(0, section.node("taxed-players").getInt(0)),
                BigDecimal.valueOf(section.node("tax-total").getDouble(0D)),
                Math.max(0, section.node("paid-players").getInt(0)),
                BigDecimal.valueOf(section.node("payout-total").getDouble(0D)));
    }

    /**
     * Starts or stops the repeating run with the module toggle.
     *
     * @param active whether the taxing module is enabled
     */
    public void setTaskActive(final boolean active) {
        final long seconds = intervalSeconds();
        if (active) {
            if (this.task != null && this.scheduledSeconds == seconds) {
                return;
            }
            if (this.task != null) {
                this.task.cancel();
                this.task = null;
            }
            this.scheduledSeconds = seconds;
            final long period = seconds * 20L;
            this.nextRunAt = System.currentTimeMillis() + seconds * 1000L;
            this.task = Bukkit.getScheduler().runTaskTimer(this.ess, new Runnable() {
                @Override
                public void run() {
                    tick();
                }
            }, period, period);
        } else if (this.task != null) {
            this.task.cancel();
            this.task = null;
            this.scheduledSeconds = 0L;
            this.nextRunAt = 0L;
        }
    }

    private void tick() {
        try {
            this.runNow();
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("the scheduled tax run could not be recorded: " + refused.getMessage());
        }
    }

    /**
     * Runs one tax and payout pass now: plans every movement off the stored balances, records the run in
     * {@code taxing.yml}, and only then moves money.
     *
     * @return the run that was recorded and applied
     * @throws IllegalStateException when {@code taxing.yml} refused the record; no balance was changed
     */
    public Run runNow() {
        synchronized (this.runLock) {
            final long now = System.currentTimeMillis();
            final long next = now + Math.max(1L, intervalSeconds()) * 1000L;
            final List<Charge> charges = new ArrayList<>();
            final List<UUID> recipients = new ArrayList<>();
            BigDecimal collected = BigDecimal.ZERO;
            final BigDecimal payout = payoutAmount();
            final boolean onlineOnly = payoutOnlineOnly();
            for (final UUID uuid : this.ess.getUsers().getAllUserUUIDs()) {
                final User user = this.ess.getUser(uuid);
                if (user == null) {
                    continue;
                }
                final BigDecimal balance = user.getMoney();
                if (balance != null && balance.signum() > 0) {
                    final BigDecimal amount = taxOn(balance);
                    if (amount.signum() > 0) {
                        charges.add(new Charge(uuid, amount));
                        collected = collected.add(amount);
                    }
                }
                if (payout.signum() > 0 && (!onlineOnly || this.ess.getServer().getPlayer(uuid) != null)) {
                    recipients.add(uuid);
                }
            }
            final BigDecimal payoutTotal = payout.multiply(BigDecimal.valueOf(recipients.size()));
            final Run run = new Run(now, charges.size(), collected, recipients.size(), payoutTotal);
            record(run, next);
            for (final Charge charge : charges) {
                final User payer = this.ess.getUser(charge.player);
                if (payer != null) {
                    payer.takeMoney(charge.amount, null, UserBalanceUpdateEvent.Cause.SPECIAL);
                }
            }
            for (final UUID uuid : recipients) {
                final User payee = this.ess.getUser(uuid);
                if (payee != null) {
                    pay(payee, payout);
                }
            }
            this.lastRun = run;
            this.nextRunAt = next;
            return run;
        }
    }

    /** Pays a player the run's amount, clamped so a full account is never pushed past the max-money limit. */
    private void pay(final User payee, final BigDecimal amount) {
        final BigDecimal balance = payee.getMoney();
        final BigDecimal room = this.ess.getSettings().getMaxMoney().subtract(balance == null ? BigDecimal.ZERO : balance);
        final BigDecimal credit = room.compareTo(amount) < 0 ? room : amount;
        if (credit.signum() <= 0) {
            return;
        }
        try {
            payee.giveMoney(credit, null, UserBalanceUpdateEvent.Cause.SPECIAL);
        } catch (final MaxMoneyException refused) {
            Essence.getWrappedLogger().warning("the tax payout to " + payee.getName() + " was refused: "
                    + refused.getMessage());
        }
    }

    /**
     * The tax charged on one balance: percent plus flat, capped, and nothing at or below the exemption threshold.
     *
     * @param balance the balance before tax
     * @return the amount to take, never more than the balance
     */
    public BigDecimal taxOn(final BigDecimal balance) {
        if (balance == null || balance.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        if (balance.compareTo(taxExemptBelow()) <= 0) {
            return BigDecimal.ZERO;
        }
        final BigDecimal percent = balance.multiply(taxPercent()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal amount = percent.add(taxFlat());
        final BigDecimal cap = taxCap();
        if (amount.compareTo(cap) > 0) {
            amount = cap;
        }
        if (amount.signum() < 0) {
            return BigDecimal.ZERO;
        }
        return amount.compareTo(balance) > 0 ? balance : amount;
    }

    /**
     * Writes the run to {@code taxing.yml} before any balance moves; a refused write restores the file's root node.
     */
    private void record(final Run run, final long next) {
        final CommentedConfigurationNode stored = this.config.getRootNode().copy();
        this.config.setProperty("last-run.at", run.at());
        this.config.setProperty("last-run.taxed-players", run.taxedPlayers());
        this.config.setProperty("last-run.tax-total", run.taxTotal().doubleValue());
        this.config.setProperty("last-run.paid-players", run.paidPlayers());
        this.config.setProperty("last-run.payout-total", run.payoutTotal().doubleValue());
        this.config.setProperty("next-run", next);
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.getRootNode().from(stored);
            throw new IllegalStateException("taxing.yml refused the write of the tax run: " + refused.getMessage(),
                    refused);
        }
    }

    /**
     * The last recorded run.
     *
     * @return the last run, or null when no run has been recorded
     */
    public Run lastRun() {
        return this.lastRun;
    }

    /**
     * When the next run is due, in epoch milliseconds, or zero while the task is off.
     *
     * @return the next run timestamp
     */
    public long nextRunAt() {
        return this.nextRunAt;
    }

    /**
     * The seconds between two runs, from {@code taxing.interval-seconds}.
     *
     * @return the interval in seconds, at least one
     */
    public long intervalSeconds() {
        return Math.max(1L, config().getLong("taxing.interval-seconds", DEFAULT_INTERVAL_SECONDS));
    }

    /**
     * The percent of a balance taxed each run, from {@code taxing.tax.percent}.
     *
     * @return the percent
     */
    public BigDecimal taxPercent() {
        return BigDecimal.valueOf(Math.max(0D, config().getDouble("taxing.tax.percent", DEFAULT_TAX_PERCENT)));
    }

    /**
     * The flat amount added to each tax, from {@code taxing.tax.flat}.
     *
     * @return the flat amount
     */
    public BigDecimal taxFlat() {
        return BigDecimal.valueOf(Math.max(0D, config().getDouble("taxing.tax.flat", DEFAULT_TAX_FLAT)));
    }

    /**
     * The most any one player is taxed per run, from {@code taxing.tax.cap}.
     *
     * @return the cap
     */
    public BigDecimal taxCap() {
        return BigDecimal.valueOf(Math.max(0D, config().getDouble("taxing.tax.cap", DEFAULT_TAX_CAP)));
    }

    /**
     * The balance at or below which no tax is charged, from {@code taxing.tax.exempt-below}.
     *
     * @return the exemption threshold
     */
    public BigDecimal taxExemptBelow() {
        return BigDecimal.valueOf(Math.max(0D, config().getDouble("taxing.tax.exempt-below",
                DEFAULT_TAX_EXEMPT_BELOW)));
    }

    /**
     * The amount each payout pays, from {@code taxing.payout.amount}; zero turns payouts off.
     *
     * @return the payout amount
     */
    public BigDecimal payoutAmount() {
        return BigDecimal.valueOf(Math.max(0D, config().getDouble("taxing.payout.amount", DEFAULT_PAYOUT_AMOUNT)));
    }

    /**
     * Whether a payout goes only to players who are online, from {@code taxing.payout.online-only}.
     *
     * @return true when offline players are left out of the payout
     */
    public boolean payoutOnlineOnly() {
        return config().getBoolean("taxing.payout.online-only", false);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** One planned tax charge, held off the balance until the run is recorded. */
    private static final class Charge {

        private final UUID player;
        private final BigDecimal amount;

        private Charge(final UUID player, final BigDecimal amount) {
            this.player = player;
            this.amount = amount;
        }
    }

    /** A parsed {@code taxing.yml} that is not yet the last run being served. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Run lastRun;

        private Candidate(final CommentedConfigurationNode root, final Run lastRun) {
            this.root = root;
            this.lastRun = lastRun;
        }
    }

    /** What one tax and payout run did. */
    public static final class Run {

        private final long at;
        private final int taxedPlayers;
        private final BigDecimal taxTotal;
        private final int paidPlayers;
        private final BigDecimal payoutTotal;

        private Run(final long at, final int taxedPlayers, final BigDecimal taxTotal, final int paidPlayers,
                    final BigDecimal payoutTotal) {
            this.at = at;
            this.taxedPlayers = taxedPlayers;
            this.taxTotal = taxTotal;
            this.paidPlayers = paidPlayers;
            this.payoutTotal = payoutTotal;
        }

        /** @return when the run started, in epoch milliseconds */
        public long at() {
            return this.at;
        }

        /** @return how many players were taxed */
        public int taxedPlayers() {
            return this.taxedPlayers;
        }

        /** @return the total tax collected */
        public BigDecimal taxTotal() {
            return this.taxTotal;
        }

        /** @return how many players were paid */
        public int paidPlayers() {
            return this.paidPlayers;
        }

        /** @return the total payout */
        public BigDecimal payoutTotal() {
            return this.payoutTotal;
        }
    }
}
