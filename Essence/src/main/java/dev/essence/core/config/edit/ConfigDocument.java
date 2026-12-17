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
package dev.essence.core.config.edit;

import dev.essence.core.CommandSource;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.reload.ConfigReloadService;
import dev.essence.core.config.reload.ReloadReport;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * One configuration file held as a draft the menus can edit, with the save path every file shares.
 *
 * <p>A save is four steps and the first one is the one that matters: the draft is handed to the store's own rules
 * <em>before</em> anything is written, so a value the store would refuse never reaches the disk - not written and
 * rolled back, not written at all. Only a draft the store accepts is backed up (a timestamped copy of the file as it
 * was) and written, and then the written file is validated once more as a guard against a write that produced
 * something other than the draft. A save that passes reloads the file through the same service the command uses, so
 * the new value is live without a restart and an invalid file still cannot become live.</p>
 */
public abstract class ConfigDocument {
    private static final String BACKUP_TIME = "yyyyMMdd'T'HHmmss";

    private final String id;
    private final String targetId;
    private final File file;
    private final byte[] original;
    private boolean dirty;

    /**
     * Holds one file's draft.
     *
     * @param id the name the menu shows, such as {@code kits.yml}
     * @param targetId the reload service target that reads and validates this file
     * @param file the file the draft is written to
     * @param original the bytes the file held when the draft was opened, restored when a save is refused
     */
    protected ConfigDocument(final String id, final String targetId, final File file, final byte[] original) {
        this.id = id;
        this.targetId = targetId;
        this.file = file;
        this.original = original;
    }

    /**
     * The paths a browse page offers, deepest leaves only, so a page never hides a value behind a section.
     *
     * @return the paths, sorted
     */
    public abstract List<String> paths();

    /**
     * Returns whether the value at a path is a list.
     *
     * @param path the path inside the file
     * @return true when the file holds a list there
     */
    public abstract boolean isList(String path);

    /**
     * Renders the entries of a list, one per line, as the file spells them.
     *
     * @param path the path of the list
     * @return the entries
     */
    public abstract List<String> entries(String path);

    /**
     * Renders the value at a path for the menus.
     *
     * @param path the path inside the file
     * @return the value as text
     */
    public abstract String value(String path);

    /**
     * Writes a scalar the admin typed over the value at a path.
     *
     * @param path the path to change
     * @param text what was typed
     */
    public abstract void setValue(String path, String text);

    /**
     * Appends one entry to the list at a path.
     *
     * @param path the list to extend
     * @param text the entry, as the file spells it
     */
    public abstract void addEntry(String path, String text);

    /**
     * Replaces one entry of the list at a path, keeping its position.
     *
     * @param path the list to change
     * @param index the entry's position, from zero
     * @param text the entry, as the file spells it
     */
    public abstract void setEntry(String path, int index, String text);

    /**
     * Removes one entry from the list at a path.
     *
     * @param path the list to shorten
     * @param index the entry's position, from zero
     */
    public abstract void removeEntry(String path, int index);

    /** Writes the draft to the file; called only after the backup exists. */
    protected abstract void write() throws IOException;

    /**
     * The draft as a tree the store can judge before anything is written, or null when this document holds no tree
     * (a properties file, say) and so cannot be checked ahead of a write. A null here means the editor refuses the
     * edit rather than writing a value nobody has checked.
     *
     * @return the candidate tree, or null
     */
    public CommentedConfigurationNode candidate() {
        return null;
    }

    public String id() {
        return this.id;
    }

    public String targetId() {
        return this.targetId;
    }

    public File file() {
        return this.file;
    }

    public boolean isDirty() {
        return this.dirty;
    }

    /**
     * Whether the file on disk is no longer the file this draft was opened from, which is what a removal by position
     * has to know: an entry at index three is a different entry once somebody else has added one above it.
     *
     * <p>A file that cannot be read counts as changed. The editor can only remove by position from a list it has seen,
     * so anything that stops it confirming what it saw has to refuse rather than guess.</p>
     *
     * @return true when the bytes on disk differ from the bytes the draft was read from
     */
    public boolean changedOnDisk() {
        try {
            return !Arrays.equals(Files.readAllBytes(this.file.toPath()), this.original);
        } catch (final IOException unreadable) {
            return true;
        }
    }

    /** Marks the draft as changed, so a save knows there is something to write. */
    protected void touched() {
        this.dirty = true;
    }

    /**
     * Backs the file up, writes the draft, validates it through the store and reloads it.
     *
     * @param reload the service that validates and swaps the file
     * @param sender where the reload's own report goes once it has swapped
     * @param known the file names a reload accepts, for the report
     * @return the reasons the save was refused, or an empty list when it was written and reloaded
     */
    public final List<ConfigProblem> save(final ConfigReloadService reload, final CommandSource sender,
                                          final List<String> known) {
        if (!this.dirty) {
            return Collections.emptyList();
        }
        // Step one, before the file or a backup exists: the store judges the value it is about to be given. A file
        // whose store cannot judge a draft yet keeps the older order - write, validate, put back on refusal - so the
        // guarantee is never weaker than it was, only stronger where the store can already answer.
        final CommentedConfigurationNode candidate = this.candidate();
        if (candidate != null && reload.canInspect(this.targetId)) {
            final List<ConfigProblem> refusedBeforeWriting = reload.inspect(this.targetId, candidate);
            if (!refusedBeforeWriting.isEmpty()) {
                return refusedBeforeWriting;
            }
        }
        // Step two: a copy of the file as it was, then the write. A backup that cannot be made stops the edit.
        try {
            this.backup();
            this.write();
        } catch (final IOException failed) {
            return Collections.singletonList(ConfigProblem.of(this.file, null, "a writable file", failed.getMessage()));
        }
        // Step three: the guard on what was actually written, for a write that produced something other than the draft.
        try {
            reload.verify(this.targetId);
        } catch (final ConfigCandidateException refused) {
            this.restore();
            return refused.problems();
        }
        this.dirty = false;
        reload.reload(Collections.singletonList(this.targetId),
                results -> ReloadReport.send(sender, results, known));
        return Collections.emptyList();
    }

    private void backup() throws IOException {
        final String stamp = new SimpleDateFormat(BACKUP_TIME, Locale.ROOT).format(new Date());
        File backup = new File(this.file.getParentFile(), this.file.getName() + '.' + stamp + ".bak");
        // Two saves inside one second would otherwise share a name, and the second would erase the
        // first admin's copy of the file as it was.
        for (int copy = 2; backup.exists(); copy++) {
            backup = new File(this.file.getParentFile(), this.file.getName() + '.' + stamp + '-' + copy + ".bak");
        }
        Files.write(backup.toPath(), this.original);
    }

    private void restore() {
        try {
            Files.write(this.file.toPath(), this.original);
        } catch (final IOException failed) {
            // The refusal is already the message; a restore that also fails leaves the admin's backup as the copy.
            this.dirty = false;
        }
    }
}
