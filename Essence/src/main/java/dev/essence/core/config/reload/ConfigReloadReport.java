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
package dev.essence.core.config.reload;

import dev.essence.core.config.EssenceConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * What a reload did, file by file, for the command to report back.
 * <p>
 * A reload either reported on every file it was asked for, or refused the batch before touching anything: a file that
 * does not parse stops the whole batch, and then {@link #getAbort()} says which file and why while every store keeps
 * the values it had.
 */
public final class ConfigReloadReport {

    /** What became of one requested file. */
    public enum State {
        /** The store was reloaded from the file on disk. */
        APPLIED,
        /** The file is not on disk, so there was nothing to read. The store keeps its values. */
        SKIPPED,
        /** The file passed validation but the store threw while applying it. */
        FAILED
    }

    /** One requested file, and the counts of what changed in it. */
    public static final class FileReport {
        private final String label;
        private final State state;
        private final int total;
        private final int added;
        private final int removed;
        private final int changed;
        private final String error;
        private final EssenceConfiguration.ParseFailure refusal;

        private FileReport(final String label, final State state, final int total, final int added, final int removed,
                           final int changed, final String error, final EssenceConfiguration.ParseFailure refusal) {
            this.label = label;
            this.state = state;
            this.total = total;
            this.added = added;
            this.removed = removed;
            this.changed = changed;
            this.error = error;
            this.refusal = refusal;
        }

        static FileReport applied(final String label, final Map<String, String> before, final Map<String, String> after,
                                  final boolean countable) {
            if (!countable) {
                return new FileReport(label, State.APPLIED, -1, -1, -1, -1, null, null);
            }
            int added = 0;
            int removed = 0;
            int changed = 0;
            for (final Map.Entry<String, String> entry : after.entrySet()) {
                final String previous = before.get(entry.getKey());
                if (previous == null) {
                    added++;
                } else if (!previous.equals(entry.getValue())) {
                    changed++;
                }
            }
            for (final String name : before.keySet()) {
                if (!after.containsKey(name)) {
                    removed++;
                }
            }
            return new FileReport(label, State.APPLIED, after.size(), added, removed, changed, null, null);
        }

        static FileReport skipped(final String label) {
            return new FileReport(label, State.SKIPPED, -1, -1, -1, -1, null, null);
        }

        static FileReport failed(final String label, final Throwable error) {
            final String message = error.getMessage() == null ? error.toString() : error.getMessage();
            return new FileReport(label, State.FAILED, -1, -1, -1, -1, message, null);
        }

        static FileReport refused(final String label, final EssenceConfiguration.ParseFailure refusal) {
            return new FileReport(label, State.FAILED, -1, -1, -1, -1, null, refusal);
        }

        public String getLabel() {
            return this.label;
        }

        public State getState() {
            return this.state;
        }

        /** @return how many entries the file defines now, or -1 when this file has nothing countable */
        public int getTotal() {
            return this.total;
        }

        public int getAdded() {
            return this.added;
        }

        public int getRemoved() {
            return this.removed;
        }

        public int getChanged() {
            return this.changed;
        }

        /** @return why applying the file threw, or null */
        public String getError() {
            return this.error;
        }

        /** @return why the file was not applied, or null when it was not refused for what it says */
        public EssenceConfiguration.ParseFailure getRefusal() {
            return this.refusal;
        }

        public boolean isCounted() {
            return this.total >= 0;
        }

        public boolean isUnchanged() {
            return isCounted() && this.added == 0 && this.removed == 0 && this.changed == 0;
        }
    }

    private final List<FileReport> files;
    private final String abortedLabel;
    private final EssenceConfiguration.ParseFailure abort;
    private final String unknownFile;
    private final List<String> knownFiles;

    private ConfigReloadReport(final List<FileReport> files, final String abortedLabel,
                               final EssenceConfiguration.ParseFailure abort, final String unknownFile,
                               final List<String> knownFiles) {
        this.files = Collections.unmodifiableList(new ArrayList<>(files));
        this.abortedLabel = abortedLabel;
        this.abort = abort;
        this.unknownFile = unknownFile;
        this.knownFiles = Collections.unmodifiableList(new ArrayList<>(knownFiles));
    }

    static ConfigReloadReport completed(final List<FileReport> files) {
        return new ConfigReloadReport(files, null, null, null, Collections.emptyList());
    }

    static ConfigReloadReport aborted(final String label, final EssenceConfiguration.ParseFailure failure) {
        return new ConfigReloadReport(Collections.emptyList(), label, failure, null, Collections.emptyList());
    }

    static ConfigReloadReport unknown(final String name, final List<String> known) {
        return new ConfigReloadReport(Collections.emptyList(), null, null, name, known);
    }

    /** Whether a file failed validation, so nothing at all was reloaded. */
    public boolean isAborted() {
        return this.abort != null;
    }

    /** The whole batch was refused because this file did not pass. */
    public String getAbortedLabel() {
        return this.abortedLabel;
    }

    /** Why the batch was refused. */
    public EssenceConfiguration.ParseFailure getAbort() {
        return this.abort;
    }

    /** Whether the command named a file this plugin does not have. */
    public boolean isUnknownFile() {
        return this.unknownFile != null;
    }

    public String getUnknownFile() {
        return this.unknownFile;
    }

    /** The names the command accepts, for the reply that refuses an unknown one. */
    public List<String> getKnownFiles() {
        return this.knownFiles;
    }

    /** What each requested file did, in the order the reload ran them. */
    public List<FileReport> getFiles() {
        return this.files;
    }

    /** Whether a store threw while applying a file that had passed validation. */
    public boolean hasFailure() {
        for (final FileReport file : this.files) {
            if (file.getState() == State.FAILED) {
                return true;
            }
        }
        return false;
    }

    /** Whether the batch was applied in full and nothing about it needs the operator's attention. */
    public boolean isClean() {
        return !isAborted() && !isUnknownFile() && !hasFailure();
    }
}
