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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;

/** Persistent storage for player warnings, saved in warn.yml. */
public final class Warnings implements dev.essence.core.IConf {

    private static final char SEPARATOR = ';';
    private static final char ESCAPE = '\\';

    private final EssenceConfiguration config;
    /** The warnings being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two warnings added at once cannot lose one another. */
    private final Object writeLock = new Object();

    public Warnings(final IEssence ess) {
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), "warn.yml"));
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * Parses {@code warn.yml} into a candidate without touching the warnings the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the warnings the plugin serves, with one assignment so a reader that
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
        final Map<String, List<Warning>> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("warnings");
        for (final String playerKey : ConfigurateUtil.getKeys(section)) {
            final String player = playerKey.toLowerCase(Locale.ENGLISH);
            if (player.isEmpty()) {
                continue;
            }
            final List<Warning> entries = new ArrayList<>();
            for (final String raw : strings(section.node(playerKey))) {
                final Warning warning = Warning.parse(raw);
                if (warning != null) {
                    entries.add(warning);
                }
            }
            if (!entries.isEmpty()) {
                final List<Warning> existing = parsed.get(player);
                final List<Warning> union = merged(existing, entries);
                if (existing != null) {
                    // A merge that changes nothing visible still changed the file: say how much it folded, or a
                    // record an admin expected to see would be gone without a word.
                    final int folded = existing.size() + entries.size() - union.size();
                    if (folded > 0) {
                        Essence.getWrappedLogger().log(Level.INFO, "warn.yml spells " + player + " more than once: "
                                + folded + " duplicate warning(s) folded into one record");
                    }
                }
                parsed.put(player, union);
            }
        }
        return new Snapshot(Collections.unmodifiableMap(parsed));
    }

    /**
     * One list from the sections that spell the same player, without counting a record twice.
     *
     * <p>A file can hold both {@code Steve:} and {@code steve:} - an admin edited it, or an older {@code /warn} wrote
     * the lowercased section with the records it had already copied - and both are that player's warnings. The copies
     * are the same record rather than two, so they are counted once.</p>
     */
    private static List<Warning> merged(final List<Warning> first, final List<Warning> second) {
        final List<Warning> all = new ArrayList<>(second);
        if (first != null) {
            all.addAll(0, first);
        }
        final List<Warning> merged = new ArrayList<>(all.size());
        final Set<String> seen = new HashSet<>();
        for (final Warning warning : all) {
            if (seen.add(warning.serialize())) {
                merged.add(warning);
            }
        }
        return Collections.unmodifiableList(merged);
    }

    /**
     * The key {@code warn.yml} spells this player under, or null when the file holds no section for them.
     *
     * <p>The config path walk is case-sensitive while the store keys every player by lowercased name, so a file that
     * carries {@code Steve:} would take a write to a lowercased path as a virtual node: the record would land beside
     * the admin's entry instead of in it. {@code clear} and {@code add} resolve the spelling here, so they cannot
     * drift apart again.</p>
     */
    private static Object configuredKeyFor(final CommentedConfigurationNode section, final String key) {
        if (section == null || !section.isMap()) {
            return null;
        }
        for (final Object candidate : section.childrenMap().keySet()) {
            if (String.valueOf(candidate).equalsIgnoreCase(key)) {
                return candidate;
            }
        }
        return null;
    }

    /** The records at one node, read the way {@link EssenceConfiguration#getList} reads them. */
    private static List<String> strings(final CommentedConfigurationNode node) {
        try {
            final List<String> list = node.getList(String.class);
            return list == null ? Collections.<String>emptyList() : list;
        } catch (final SerializationException notText) {
            Essence.getWrappedLogger().warning(notText.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Records one warning against a player.
     *
     * <p>The file is written before the warning is served, which is the order {@link #clear} keeps and this method
     * did not: the snapshot was published and the write handed to a queue that only logs a refusal, so a disk that
     * refused {@code warn.yml} left `/warn` reporting a warning the file did not hold and a restart dropped it. A
     * refused write puts the section back and throws, so the caller can say the warning was not recorded.</p>
     *
     * <p>The record lands in the spelling {@code warn.yml} already uses for the player, and a second section for the
     * same player is dropped: the reader serves both as one list, so leaving a copy behind would let one of them
     * shadow the other again on a hand-edited file.</p>
     *
     * @param player the warned player's name
     * @param issuer who issued the warning, as it should read back
     * @param reason what the warning is for
     * @throws IllegalStateException if {@code warn.yml} refused the write
     */
    public void add(final String player, final String issuer, final String reason) {
        if (player == null || player.isEmpty()) {
            return;
        }
        final String key = player.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final List<Warning> entries = current.warnings.get(key);
            final List<Warning> updated = entries == null ? new ArrayList<Warning>() : new ArrayList<>(entries);
            updated.add(new Warning(System.currentTimeMillis(), issuer, reason));

            final CommentedConfigurationNode section = this.config.getSection("warnings");
            final CommentedConfigurationNode stored = section == null ? null : section.copy();
            final Object configuredKey = configuredKeyFor(section, key);
            this.config.setProperty("warnings." + (configuredKey == null ? key : configuredKey), serialize(updated));
            dropOtherSpellings(section, key, configuredKey);
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                if (section != null && stored != null) {
                    section.from(stored);
                }
                throw new IllegalStateException("warn.yml refused the write of " + player + "'s warning: "
                        + refused.getMessage(), refused);
            }

            this.snapshot = current.with(key, updated);
        }
    }

    /** Removes the sections that spell the same player differently, so one of them cannot shadow the other. */
    private static void dropOtherSpellings(final CommentedConfigurationNode section, final String key,
            final Object configuredKey) {
        if (configuredKey == null || section == null || !section.isMap()) {
            // No section existed before this write, so the one just written is the only spelling and dropping by
            // name here would remove the record that was only just put there.
            return;
        }
        for (final Object candidate : new ArrayList<>(section.childrenMap().keySet())) {
            if (candidate.equals(configuredKey) || !String.valueOf(candidate).equalsIgnoreCase(key)) {
                continue;
            }
            section.removeChild(candidate);
        }
    }

    public List<Warning> get(final String player) {
        if (player == null) {
            return Collections.emptyList();
        }
        final List<Warning> entries = this.snapshot.warnings.get(player.toLowerCase(Locale.ENGLISH));
        return entries == null ? Collections.<Warning>emptyList() : entries;
    }

    /**
     * Clears a player's warnings and returns how many were removed.
     *
     * <p>The configured key is matched case-insensitively: a hand-edited {@code warn.yml} may spell the owner
     * {@code Steve:}, and the config path walk is case-sensitive, so removing a lowercased path would resolve to a
     * virtual node, remove nothing and let the save write the warnings back.</p>
     *
     * @return the number of warnings removed, zero when the player had none
     */
    public int clear(final String player) {
        if (player == null) {
            return 0;
        }
        final String key = player.toLowerCase(Locale.ENGLISH);
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final List<Warning> removed = current.warnings.get(key);
            if (removed == null) {
                return 0;
            }

            final CommentedConfigurationNode section = this.config.getSection("warnings");
            if (section == null || !section.isMap()) {
                return 0;
            }
            final Object configuredKey = configuredKeyFor(section, key);
            if (configuredKey == null) {
                return 0;
            }

            final CommentedConfigurationNode entry = section.node(configuredKey);
            final CommentedConfigurationNode stored = entry.copy();
            try {
                entry.set(null);
            } catch (final SerializationException ex) {
                Essence.getWrappedLogger().log(Level.SEVERE, ex.getMessage(), ex);
                throw new IllegalStateException("cannot clear the warnings on " + player + " from the config", ex);
            }
            try {
                this.config.writeNow();
            } catch (final ConfigurateException refused) {
                entry.from(stored);
                throw new IllegalStateException("warn.yml refused the clear of " + player + "'s warnings: "
                        + refused.getMessage(), refused);
            }

            this.snapshot = current.without(key);
            return removed.size();
        }
    }

    public List<String> getPlayers() {
        return new ArrayList<>(this.snapshot.warnings.keySet());
    }

    private static List<String> serialize(final List<Warning> entries) {
        final List<String> serialized = new ArrayList<>();
        for (final Warning warning : entries) {
            serialized.add(warning.serialize());
        }
        return serialized;
    }

    /** One immutable set of warnings, built whole and published with a single assignment. */
    private static final class Snapshot {
        private static final Snapshot EMPTY = new Snapshot(Collections.<String, List<Warning>>emptyMap());
        private final Map<String, List<Warning>> warnings;

        private Snapshot(final Map<String, List<Warning>> warnings) {
            this.warnings = warnings;
        }

        private static Snapshot empty() {
            return EMPTY;
        }

        private Snapshot with(final String key, final List<Warning> entries) {
            final Map<String, List<Warning>> next = new LinkedHashMap<>(this.warnings);
            next.put(key, Collections.unmodifiableList(new ArrayList<>(entries)));
            return new Snapshot(Collections.unmodifiableMap(next));
        }

        private Snapshot without(final String key) {
            final Map<String, List<Warning>> next = new LinkedHashMap<>(this.warnings);
            next.remove(key);
            return new Snapshot(Collections.unmodifiableMap(next));
        }
    }

    /** A parsed {@code warn.yml} and the warnings it holds, waiting for the tick that swaps it in. */
    public static final class Candidate {
        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    /** A single warning record. */
    public static final class Warning {
        private final long time;
        private final String issuer;
        private final String reason;

        Warning(final long time, final String issuer, final String reason) {
            this.time = time;
            this.issuer = issuer;
            this.reason = reason;
        }

        public long getTime() {
            return time;
        }

        public String getIssuer() {
            return issuer;
        }

        public String getReason() {
            return reason;
        }

        String serialize() {
            return String.valueOf(time) + SEPARATOR + escape(issuer) + SEPARATOR + escape(reason);
        }

        static Warning parse(final String raw) {
            if (raw == null) {
                return null;
            }
            final String[] parts = splitRecord(raw, 3);
            if (parts.length != 3) {
                return null;
            }
            try {
                return new Warning(Long.parseLong(parts[0]), unescape(parts[1]), unescape(parts[2]));
            } catch (final NumberFormatException e) {
                return null;
            }
        }

        /**
         * Splits a record into at most {@code limit} fields without breaking on an escaped separator, so a
         * reason or issuer containing {@code ;} cannot shift the layout.
         */
        private static String[] splitRecord(final String raw, final int limit) {
            final List<String> fields = new ArrayList<>(limit);
            final StringBuilder current = new StringBuilder(raw.length());
            for (int i = 0; i < raw.length(); i++) {
                final char c = raw.charAt(i);
                if (c == ESCAPE && i + 1 < raw.length()) {
                    current.append(c).append(raw.charAt(i + 1));
                    i++;
                    continue;
                }
                if (c == SEPARATOR && fields.size() < limit - 1) {
                    fields.add(current.toString());
                    current.setLength(0);
                    continue;
                }
                current.append(c);
            }
            fields.add(current.toString());
            return fields.toArray(new String[0]);
        }

        static String escape(final String value) {
            if (value == null) {
                return "";
            }
            final String flattened = value.replace('\n', ' ').replace('\r', ' ');
            final StringBuilder escaped = new StringBuilder(flattened.length());
            for (int i = 0; i < flattened.length(); i++) {
                final char c = flattened.charAt(i);
                if (c == ESCAPE || c == SEPARATOR) {
                    escaped.append(ESCAPE);
                }
                escaped.append(c);
            }
            return escaped.toString();
        }

        static String unescape(final String value) {
            if (value == null) {
                return "";
            }
            final StringBuilder plain = new StringBuilder(value.length());
            for (int i = 0; i < value.length(); i++) {
                final char c = value.charAt(i);
                if (c == ESCAPE && i + 1 < value.length()) {
                    final char next = value.charAt(i + 1);
                    if (next == ESCAPE || next == SEPARATOR) {
                        plain.append(next);
                        i++;
                        continue;
                    }
                }
                plain.append(c);
            }
            return plain.toString();
        }
    }
}
