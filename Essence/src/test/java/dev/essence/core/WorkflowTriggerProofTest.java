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

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A throwaway case whose only job is to make this branch buildable: it exists so the `pull_request` trigger change in
 * `build-pr.yml` can be observed firing for a PR based on a feature branch. The branch is never merged.
 */
public class WorkflowTriggerProofTest {

    @Test
    public void theBranchBuilds() {
        assertTrue(true, "this case only has to run, not assert anything about the plugin");
    }
}
