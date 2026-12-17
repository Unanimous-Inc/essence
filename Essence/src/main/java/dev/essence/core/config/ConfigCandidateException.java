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
package dev.essence.core.config;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Refuses a candidate configuration that must not be swapped in, carrying every reason found.
 *
 * <p>A store that reads several files or several entries of one file collects all of its problems here rather than
 * stopping at the first, so one reload gets the admin the whole list of what to fix.</p>
 */
public class ConfigCandidateException extends Exception {
    private static final long serialVersionUID = 1L;

    private final transient List<ConfigProblem> problems;

    /**
     * Refuses a candidate for the given reasons.
     *
     * @param problems the reasons, at least one
     */
    public ConfigCandidateException(final List<ConfigProblem> problems) {
        super(problems.isEmpty() ? "the candidate was refused" : problems.get(0).describe());
        this.problems = Collections.unmodifiableList(new ArrayList<>(problems));
    }

    /**
     * Refuses a candidate for one reason.
     *
     * @param problem the reason
     */
    public ConfigCandidateException(final ConfigProblem problem) {
        this(Collections.singletonList(problem));
    }

    public List<ConfigProblem> problems() {
        return this.problems;
    }
}
