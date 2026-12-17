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

import dev.essence.core.config.ConfigProblem;

import java.util.Collections;
import java.util.List;

/**
 * What one file's reload did: still queued, refused with reasons, swapped with counts, or a name no file has.
 */
public final class ReloadResult {

    /** Where one file's reload stands when the reload reports back. */
    public enum Status {
        /** The file parsed and validated; its swap runs on the next tick. */
        QUEUED,
        /** The file was refused and the running configuration was left untouched. */
        REFUSED,
        /** No registered file has this name. */
        UNKNOWN,
        /** The swap itself threw, which is a defect rather than a bad file. */
        FAILED
    }

    private final String id;
    private final Status status;
    private final List<ConfigProblem> problems;
    private ChangeCounts counts;
    private String failure;

    private ReloadResult(final String id, final Status status, final List<ConfigProblem> problems) {
        this.id = id;
        this.status = status;
        this.problems = problems;
        this.counts = ChangeCounts.NONE;
    }

    static ReloadResult queued(final String id) {
        return new ReloadResult(id, Status.QUEUED, Collections.emptyList());
    }

    static ReloadResult refused(final String id, final List<ConfigProblem> problems) {
        return new ReloadResult(id, Status.REFUSED, problems);
    }

    static ReloadResult unknown(final String id) {
        return new ReloadResult(id, Status.UNKNOWN, Collections.emptyList());
    }

    static ReloadResult defective(final String id, final RuntimeException cause) {
        final ReloadResult result = new ReloadResult(id, Status.FAILED, Collections.emptyList());
        result.failed(cause);
        return result;
    }

    /**
     * Records that the swap has run and what moved.
     *
     * @param applied what the swap changed
     */
    void applied(final ChangeCounts applied) {
        this.counts = applied;
    }

    /**
     * Records that the swap threw. The file was validated, so this is a defect in the store rather than a bad edit.
     *
     * @param cause what the swap threw
     */
    void failed(final RuntimeException cause) {
        this.failure = cause.getClass().getSimpleName() + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
    }

    public String id() {
        return this.id;
    }

    public Status status() {
        return this.status;
    }

    public List<ConfigProblem> problems() {
        return this.problems;
    }

    public ChangeCounts counts() {
        return this.counts;
    }

    public String failure() {
        return this.failure;
    }

    /**
     * Returns whether this file's reload left the running configuration untouched.
     *
     * @return true when the file was refused or unknown, or its swap threw
     */
    public boolean isRefused() {
        return this.status == Status.REFUSED || this.status == Status.UNKNOWN || this.status == Status.FAILED;
    }
}
