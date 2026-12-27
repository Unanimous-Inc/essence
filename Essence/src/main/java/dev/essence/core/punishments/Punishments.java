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
package dev.essence.core.punishments;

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
import org.spongepowered.configurate.serialize.SerializationException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The punishment history and templates in {@code punishments.yml}.
 *
 * <p>An entry is written to the file before the store serves it: the snapshot every reader is handed is rebuilt only
 * after the write succeeded, and a refused write restores the section to exactly what it held, so a history line
 * that never reached the disk is never answered to an operator as if it had.</p>
 */
public final class Punishments implements IConf {

    public static final String FILE_NAME = "punishments.yml";
    public static final int DEFAULT_HISTORY_LIMIT = 50;

    private final Essence ess;
    private final EssenceConfiguration config;
    private volatile Snapshot snapshot = Snapshot.empty();
    private final Object writeLock = new Object();

    /**
     * Loads the store from {@code punishments.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Punishments(final Essence ess) {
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
     * Parses {@code punishments.yml} into a candidate without touching what the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the history and templates the plugin serves.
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
        final List<PunishmentEntry> entries = new ArrayList<>();
        final CommentedConfigurationNode section = root.node("punishments", "entries");
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final CommentedConfigurationNode node = section.node(key);
            final PunishmentType type = PunishmentType.parse(node.node("type").getString(""));
            if (type == null) {
                continue;
            }
            final UUID target = uuidOf(node.node("target").getString(""));
            if (target == null) {
                continue;
            }
            entries.add(new PunishmentEntry(key, type, uuidOf(node.node("staff").getString("")),
                    node.node("staff-name").getString(""), target, node.node("target-name").getString(""),
                    node.node("reason").getString(""), node.node("at").getLong(0L),
                    node.node("until").getLong(0L)));
        }
        final Map<String, PunishmentTemplate> templates = new LinkedHashMap<>();
        final CommentedConfigurationNode templateSection = root.node("templates");
        for (final String key : ConfigurateUtil.getKeys(templateSection)) {
            final CommentedConfigurationNode node = templateSection.node(key);
            final PunishmentType type = PunishmentType.parse(node.node("type").getString(""));
            if (type == null) {
                continue;
            }
            templates.put(key.toLowerCase(Locale.ENGLISH), new PunishmentTemplate(key.toLowerCase(Locale.ENGLISH),
                    type, node.node("reason").getString(""), node.node("duration-seconds").getLong(0L)));
        }
        return new Snapshot(Collections.unmodifiableList(entries), Collections.unmodifiableMap(templates));
    }

    private static UUID uuidOf(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (final IllegalArgumentException notAUuid) {
            return null;
        }
    }

    /** Every entry, oldest first. */
    public List<PunishmentEntry> all() {
        return this.snapshot.entries;
    }

    /**
     * The entries recorded against one target, oldest first.
     *
     * @param target the punished player's uuid
     * @return the entries
     */
    public List<PunishmentEntry> history(final UUID target) {
        final List<PunishmentEntry> entries = new ArrayList<>();
        for (final PunishmentEntry entry : this.snapshot.entries) {
            if (entry.getTarget().equals(target)) {
                entries.add(entry);
            }
        }
        return entries;
    }

    /** Every template, keyed by name. */
    public Map<String, PunishmentTemplate> templates() {
        return this.snapshot.templates;
    }

    /**
     * The template under a name.
     *
     * @param name the template name, any case
     * @return the template, or null when none has that name
     */
    public PunishmentTemplate template(final String name) {
        return name == null ? null : this.snapshot.templates.get(name.toLowerCase(Locale.ENGLISH));
    }

    /**
     * Writes one punishment into the history before the store serves it.
     *
     * @param type the punishment kind
     * @param staff the staff member's uuid, or null for the console
     * @param staffName the staff member's name
     * @param target the punished player's uuid
     * @param targetName the punished player's name
     * @param reason the reason given
     * @param until when the punishment ends, in milliseconds, or 0 for a permanent one
     * @return the entry as it was written
     * @throws IllegalStateException when the file refused the write, with nothing changed
     */
    public PunishmentEntry record(final PunishmentType type, final UUID staff, final String staffName,
                                  final UUID target, final String targetName, final String reason,
                                  final long until) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode held = heldSection();
            final int next = this.config.getRootNode().node("punishments", "next-id").getInt(1);
            final String id = String.valueOf(next);
            final String base = "punishments.entries." + id;
            this.config.setProperty("punishments.next-id", next + 1);
            this.config.setProperty(base + ".type", type.name());
            if (staff != null) {
                this.config.setProperty(base + ".staff", staff.toString());
            }
            this.config.setProperty(base + ".staff-name", staffName);
            this.config.setProperty(base + ".target", target.toString());
            this.config.setProperty(base + ".target-name", targetName);
            this.config.setProperty(base + ".reason", reason == null ? "" : reason);
            this.config.setProperty(base + ".at", System.currentTimeMillis());
            this.config.setProperty(base + ".until", until);
            trim(target, id);
            writeOrRestore(held);
            publish();
            return this.snapshot.entries.get(this.snapshot.entries.size() - 1);
        }
    }

    /**
     * Records a punishment, reporting a refused write as a warning instead of undoing the punishment itself.
     *
     * @param type the punishment kind
     * @param staff the staff member's uuid, or null for the console
     * @param staffName the staff member's name
     * @param target the punished player's uuid
     * @param targetName the punished player's name
     * @param reason the reason given
     * @param until when the punishment ends, in milliseconds, or 0 for a permanent one
     * @return true when the entry reached the file
     */
    public boolean recordQuietly(final PunishmentType type, final UUID staff, final String staffName,
                                 final UUID target, final String targetName, final String reason,
                                 final long until) {
        try {
            record(type, staff, staffName, target, targetName, reason, until);
            return true;
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().warning("The " + type.name() + " on " + targetName
                    + " was not written to " + FILE_NAME + ": " + refused.getMessage());
            return false;
        }
    }

    /**
     * Writes or replaces one template.
     *
     * @param template the template
     * @throws IllegalStateException when the file refused the write, with the previous templates kept
     */
    public void addTemplate(final PunishmentTemplate template) {
        synchronized (this.writeLock) {
            final CommentedConfigurationNode held = heldSection();
            final String base = "templates." + template.getName();
            this.config.setProperty(base + ".type", template.getType().name());
            this.config.setProperty(base + ".reason", template.getReason());
            this.config.setProperty(base + ".duration-seconds", template.getDurationSeconds());
            writeOrRestore(held);
            publish();
        }
    }

    /**
     * Removes one template.
     *
     * @param name the template name
     * @return true when there was a template to remove
     * @throws IllegalStateException when the file refused the write, with the template kept
     */
    public boolean removeTemplate(final String name) {
        final String key = name.toLowerCase(Locale.ENGLISH);
        if (!this.snapshot.templates.containsKey(key)) {
            return false;
        }
        synchronized (this.writeLock) {
            final CommentedConfigurationNode held = heldSection();
            removeNode("templates", key);
            writeOrRestore(held);
            publish();
            return true;
        }
    }

    private void trim(final UUID target, final String newestId) {
        final int limit = historyLimit();
        if (limit <= 0) {
            return;
        }
        final List<String> mine = new ArrayList<>();
        final CommentedConfigurationNode entries = this.config.getRootNode().node("punishments", "entries");
        for (final String key : ConfigurateUtil.getKeys(entries)) {
            if (target.toString().equals(entries.node(key).node("target").getString(""))) {
                mine.add(key);
            }
        }
        while (mine.size() > limit) {
            final String oldest = mine.remove(0);
            if (!oldest.equals(newestId)) {
                removeNode("punishments", "entries", oldest);
            }
        }
    }

    private CommentedConfigurationNode heldSection() {
        final CommentedConfigurationNode section = this.config.getSection("punishments");
        return section == null ? null : section.copy();
    }

    private void removeNode(final Object... path) {
        try {
            this.config.getRootNode().node(path).set(null);
        } catch (final SerializationException impossible) {
            throw new IllegalStateException("could not clear " + FILE_NAME + " at that path", impossible);
        }
    }

    private void writeOrRestore(final CommentedConfigurationNode held) {
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            final CommentedConfigurationNode section = this.config.getSection("punishments");
            if (section != null && held != null) {
                section.from(held);
            }
            throw new IllegalStateException(FILE_NAME + " refused the write: " + refused.getMessage(), refused);
        }
    }

    private void publish() {
        this.snapshot = build(this.config.getRootNode());
    }

    private Settings settings() {
        return (Settings) this.ess.getSettings();
    }

    /** The most entries one target keeps, or 0 for no limit. */
    public int historyLimit() {
        return Math.max(0, settings().getConfig().getInt("punishments.history-limit", DEFAULT_HISTORY_LIMIT));
    }

    /** Whether applying a template needs the `confirm` word after the target. */
    public boolean confirmApply() {
        return settings().getConfig().getBoolean("punishments.confirm-apply", true);
    }

    /** One parsed candidate set of history and templates, waiting to be applied. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    /** An immutable view of the history and templates. */
    private static final class Snapshot {

        private final List<PunishmentEntry> entries;
        private final Map<String, PunishmentTemplate> templates;

        Snapshot(final List<PunishmentEntry> entries, final Map<String, PunishmentTemplate> templates) {
            this.entries = entries;
            this.templates = templates;
        }

        static Snapshot empty() {
            return new Snapshot(Collections.<PunishmentEntry>emptyList(),
                    Collections.<String, PunishmentTemplate>emptyMap());
        }
    }
}
