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
package dev.essence.core.reports;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The player report store: every {@code /report} and what staff did with it, kept in {@code reports.yml}.
 *
 * <p>A report is written before it is served, so a report a staff member is shown always exists on disk. A refused
 * write puts the root node back and throws, and the caller tells the reporter the report was not filed: a report that
 * only lives in memory would vanish on the next restart and leave the reporter believing it had been sent.</p>
 *
 * <p>The snapshot is published with one assignment, so a reader that took the previous one never sees a half-updated
 * queue.</p>
 */
public final class Reports implements IConf {

    public static final String FILE_NAME = "reports.yml";
    public static final int DEFAULT_COOLDOWN_SECONDS = 300;
    public static final int DEFAULT_MAX_REASON_LENGTH = 160;

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The reports being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two reports filed at once cannot share an id. */
    private final Object writeLock = new Object();

    /**
     * Loads the store from {@code reports.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Reports(final Essence ess) {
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
     * Parses {@code reports.yml} into a candidate without touching the queue the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the queue the plugin serves, with one assignment so a reader that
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
        final Map<Integer, Report> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("reports");
        int highest = 0;
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final int id;
            try {
                id = Integer.parseInt(key);
            } catch (final NumberFormatException notANumber) {
                Essence.getWrappedLogger().warning("reports.yml: '" + key + "' is not a report id; that entry is ignored");
                continue;
            }
            final CommentedConfigurationNode node = section.node(key);
            final Status status = Status.of(node.node("status").getString("open"));
            parsed.put(id, new Report(id, uuidOf(node.node("reporter").getString("")),
                    text(node.node("reporter-name").getString("")), uuidOf(node.node("target").getString("")),
                    text(node.node("target-name").getString("")), text(node.node("reason").getString("")),
                    Math.max(0L, node.node("created").getLong(0L)), status,
                    text(node.node("handler").getString("")), Math.max(0L, node.node("handled-at").getLong(0L))));
            highest = Math.max(highest, id);
        }
        final int nextId = Math.max(highest + 1, Math.max(1, root.node("next-id").getInt(1)));
        return new Snapshot(Collections.unmodifiableMap(parsed), nextId);
    }

    private static UUID uuidOf(final String text) {
        try {
            return UUID.fromString(text);
        } catch (final IllegalArgumentException notAUuid) {
            return new UUID(0L, 0L);
        }
    }

    private static String text(final String value) {
        return value == null ? "" : value;
    }

    /**
     * Files a report, writing it to {@code reports.yml} before it is served.
     *
     * @param reporter the reporting player's UUID
     * @param reporterName the reporting player's name
     * @param target the reported player's UUID
     * @param targetName the reported player's name
     * @param reason why the player was reported
     * @return the filed report, carrying the id staff answer it by
     * @throws IllegalStateException if {@code reports.yml} refused the write, naming the refusal
     */
    public Report submit(final UUID reporter, final String reporterName, final UUID target, final String targetName,
                         final String reason) {
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Report report = new Report(current.getNextId(), reporter, text(reporterName), target,
                    text(targetName), text(reason), System.currentTimeMillis(), Status.OPEN, "", 0L);
            write(report, current.getNextId() + 1);
            this.snapshot = current.with(report, current.getNextId() + 1);
            return report;
        }
    }

    /**
     * Moves a report to a new status, writing it to {@code reports.yml} before the queue serves it.
     *
     * @param id the report id
     * @param status the status the report moves to
     * @param handler the staff member answering it
     * @return the report as it now stands, or null when no report has that id
     * @throws IllegalStateException if {@code reports.yml} refused the write, naming the refusal
     */
    public Report setStatus(final int id, final Status status, final String handler) {
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Report existing = current.get(id);
            if (existing == null) {
                return null;
            }
            final Report updated = existing.withStatus(status, text(handler), System.currentTimeMillis());
            write(updated, current.getNextId());
            this.snapshot = current.with(updated, current.getNextId());
            return updated;
        }
    }

    /**
     * The report still waiting for staff that names this reporter-target pair, if any.
     *
     * @param reporter the reporting player's UUID
     * @param target the reported player's UUID
     * @return the waiting report, or null when the pair has none
     */
    public Report waitingReportBy(final UUID reporter, final UUID target) {
        if (reporter == null || target == null) {
            return null;
        }
        for (final Report report : this.snapshot.all()) {
            if (report.getStatus().isWaiting()
                    && reporter.equals(report.getReporter()) && target.equals(report.getTarget())) {
                return report;
            }
        }
        return null;
    }

    /**
     * How long the player must wait before filing another report.
     *
     * @param reporter the reporting player's UUID
     * @return the milliseconds left of the cooldown, zero when a report may be filed now
     */
    public long cooldownRemaining(final UUID reporter) {
        final long cooldown = Math.max(0, cooldownSeconds()) * TimeUnit.SECONDS.toMillis(1L);
        if (cooldown == 0L || reporter == null) {
            return 0L;
        }
        final Report latest = this.snapshot.latestBy(reporter);
        if (latest == null) {
            return 0L;
        }
        final long elapsed = System.currentTimeMillis() - latest.getCreated();
        return elapsed >= cooldown ? 0L : cooldown - elapsed;
    }

    /**
     * The report with the given id.
     *
     * @param id the report id
     * @return the report, or null when no report has that id
     */
    public Report get(final int id) {
        return this.snapshot.get(id);
    }

    /**
     * Every report in the order they were filed.
     *
     * @return the reports, never null
     */
    public List<Report> all() {
        return this.snapshot.all();
    }

    /**
     * The reports in a given status, in the order they were filed.
     *
     * @param status the status to match
     * @return the reports, never null
     */
    public List<Report> byStatus(final Status status) {
        final List<Report> matching = new ArrayList<>();
        for (final Report report : this.snapshot.all()) {
            if (report.getStatus() == status) {
                matching.add(report);
            }
        }
        return matching;
    }

    /**
     * The reports a staff member may see: one per status they hold the node for.
     *
     * @param allowed the statuses the staff member holds a visibility node for
     * @return the visible reports, never null
     */
    public List<Report> visible(final Collection<Status> allowed) {
        final List<Report> matching = new ArrayList<>();
        for (final Report report : this.snapshot.all()) {
            if (allowed.contains(report.getStatus())) {
                matching.add(report);
            }
        }
        return matching;
    }

    /**
     * How many reports are still waiting for a staff member, from {@link Status#OPEN}.
     *
     * @return the count of open reports
     */
    public int openCount() {
        int count = 0;
        for (final Report report : this.snapshot.all()) {
            if (report.getStatus() == Status.OPEN) {
                count++;
            }
        }
        return count;
    }

    private void write(final Report report, final int nextId) {
        final CommentedConfigurationNode stored = this.config.getRootNode().copy();
        final String path = "reports." + report.getId();
        this.config.setProperty("next-id", nextId);
        this.config.setProperty(path + ".reporter", report.getReporter().toString());
        this.config.setProperty(path + ".reporter-name", report.getReporterName());
        this.config.setProperty(path + ".target", report.getTarget().toString());
        this.config.setProperty(path + ".target-name", report.getTargetName());
        this.config.setProperty(path + ".reason", report.getReason());
        this.config.setProperty(path + ".created", report.getCreated());
        this.config.setProperty(path + ".status", report.getStatus().id());
        this.config.setProperty(path + ".handler", report.getHandler());
        this.config.setProperty(path + ".handled-at", report.getHandledAt());
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.getRootNode().from(stored);
            throw new IllegalStateException("reports.yml refused the write of report " + report.getId() + ": "
                    + refused.getMessage(), refused);
        }
    }

    /**
     * The seconds a player must wait between two reports, from {@code reports.cooldown-seconds}.
     *
     * @return the cooldown in seconds
     */
    public int cooldownSeconds() {
        return config().getInt("reports.cooldown-seconds", DEFAULT_COOLDOWN_SECONDS);
    }

    /**
     * The longest reason a report accepts, from {@code reports.max-reason-length}.
     *
     * @return the reason length cap
     */
    public int maxReasonLength() {
        return config().getInt("reports.max-reason-length", DEFAULT_MAX_REASON_LENGTH);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** Every report the store serves, plus the id the next report will take. */
    private static final class Snapshot {

        private final Map<Integer, Report> reports;
        private final int nextId;

        private Snapshot(final Map<Integer, Report> reports, final int nextId) {
            this.reports = reports;
            this.nextId = nextId;
        }

        private static Snapshot empty() {
            return new Snapshot(Collections.<Integer, Report>emptyMap(), 1);
        }

        private int getNextId() {
            return this.nextId;
        }

        private Report get(final int id) {
            return this.reports.get(Integer.valueOf(id));
        }

        private List<Report> all() {
            return Collections.unmodifiableList(new ArrayList<>(this.reports.values()));
        }

        private Report latestBy(final UUID reporter) {
            Report latest = null;
            for (final Report report : this.reports.values()) {
                if (reporter.equals(report.getReporter())
                        && (latest == null || report.getCreated() > latest.getCreated())) {
                    latest = report;
                }
            }
            return latest;
        }

        private Snapshot with(final Report report, final int nextId) {
            final Map<Integer, Report> copy = new LinkedHashMap<>(this.reports);
            copy.put(Integer.valueOf(report.getId()), report);
            return new Snapshot(Collections.unmodifiableMap(copy), nextId);
        }
    }

    /** A parsed {@code reports.yml} that is not yet the queue being served. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    /** Where a report stands in the staff queue. */
    public enum Status {

        OPEN("open"),
        CLAIMED("claimed"),
        CLOSED("closed"),
        DISMISSED("dismissed");

        private final String id;

        Status(final String id) {
            this.id = id;
        }

        /**
         * The word {@code reports.yml} and {@code /reports list} spell this status with.
         *
         * @return the status id
         */
        public String id() {
            return this.id;
        }

        /**
         * Reads a status back from its id, falling back to {@link #OPEN}.
         *
         * @param text the stored id
         * @return the status
         */
        public static Status of(final String text) {
            final String wanted = text == null ? "" : text.toLowerCase(Locale.ENGLISH);
            for (final Status status : values()) {
                if (status.id.equals(wanted)) {
                    return status;
                }
            }
            return OPEN;
        }

        /**
         * Whether a report in this status is still waiting for staff.
         *
         * @return true for {@link #OPEN} and {@link #CLAIMED}
         */
        public boolean isWaiting() {
            return this == OPEN || this == CLAIMED;
        }
    }

    /** One player's report of another, and what staff did about it. */
    public static final class Report {

        private final int id;
        private final UUID reporter;
        private final String reporterName;
        private final UUID target;
        private final String targetName;
        private final String reason;
        private final long created;
        private final Status status;
        private final String handler;
        private final long handledAt;

        private Report(final int id, final UUID reporter, final String reporterName, final UUID target,
                       final String targetName, final String reason, final long created, final Status status,
                       final String handler, final long handledAt) {
            this.id = id;
            this.reporter = reporter;
            this.reporterName = reporterName;
            this.target = target;
            this.targetName = targetName;
            this.reason = reason;
            this.created = created;
            this.status = status;
            this.handler = handler;
            this.handledAt = handledAt;
        }

        /** @return the id staff answer this report by */
        public int getId() {
            return this.id;
        }

        /** @return the reporting player's UUID */
        public UUID getReporter() {
            return this.reporter;
        }

        /** @return the reporting player's name */
        public String getReporterName() {
            return this.reporterName;
        }

        /** @return the reported player's UUID */
        public UUID getTarget() {
            return this.target;
        }

        /** @return the reported player's name */
        public String getTargetName() {
            return this.targetName;
        }

        /** @return the reason the reporter gave */
        public String getReason() {
            return this.reason;
        }

        /** @return when the report was filed, in epoch milliseconds */
        public long getCreated() {
            return this.created;
        }

        /** @return where the report stands in the queue */
        public Status getStatus() {
            return this.status;
        }

        /** @return the staff member who last moved the report, or an empty string */
        public String getHandler() {
            return this.handler;
        }

        /** @return when staff last moved the report, in epoch milliseconds, or zero */
        public long getHandledAt() {
            return this.handledAt;
        }

        private Report withStatus(final Status newStatus, final String newHandler, final long when) {
            return new Report(this.id, this.reporter, this.reporterName, this.target, this.targetName, this.reason,
                    this.created, newStatus, newHandler, when);
        }
    }
}
