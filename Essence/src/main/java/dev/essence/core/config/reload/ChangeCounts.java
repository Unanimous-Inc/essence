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

/**
 * How many entries of one file a reload changed, added or removed. The counts are what the reload reports per file, so
 * an admin who reloads an untouched file gets a zero and an admin who has just edited an amount sees that one entry
 * moved rather than a bare "reloaded".
 */
public final class ChangeCounts {
    /** Nothing moved. */
    public static final ChangeCounts NONE = new ChangeCounts(0, 0, 0);

    private final int added;
    private final int changed;
    private final int removed;

    private ChangeCounts(final int added, final int changed, final int removed) {
        this.added = added;
        this.changed = changed;
        this.removed = removed;
    }

    /**
     * Counts one reload's changes.
     *
     * @param added entries the candidate has and the running configuration does not
     * @param changed entries both have with different values
     * @param removed entries the running configuration has and the candidate does not
     * @return the counts
     */
    public static ChangeCounts of(final int added, final int changed, final int removed) {
        return new ChangeCounts(added, changed, removed);
    }

    /**
     * Adds two counts together, for a store whose reload reads several files.
     *
     * @param other the counts to add
     * @return the sum
     */
    public ChangeCounts plus(final ChangeCounts other) {
        return new ChangeCounts(this.added + other.added, this.changed + other.changed, this.removed + other.removed);
    }

    public int added() {
        return this.added;
    }

    public int changed() {
        return this.changed;
    }

    public int removed() {
        return this.removed;
    }

    /**
     * Returns whether the candidate left the running configuration as it was.
     *
     * @return true when nothing was added, changed or removed
     */
    public boolean isEmpty() {
        return this.added == 0 && this.changed == 0 && this.removed == 0;
    }

    /**
     * Renders the counts as one clause, for the reload report.
     *
     * @return the clause
     */
    public String summary() {
        if (this.isEmpty()) {
            return "no changes";
        }
        final StringBuilder text = new StringBuilder();
        append(text, this.changed, "changed");
        append(text, this.added, "added");
        append(text, this.removed, "removed");
        return text.toString();
    }

    private static void append(final StringBuilder text, final int count, final String word) {
        if (count == 0) {
            return;
        }
        if (text.length() > 0) {
            text.append(", ");
        }
        text.append(count).append(' ').append(word);
    }

    @Override
    public String toString() {
        return this.summary();
    }
}
