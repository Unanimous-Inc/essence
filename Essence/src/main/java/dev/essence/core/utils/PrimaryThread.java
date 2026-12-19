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
package dev.essence.core.utils;

import dev.essence.core.IEssence;
import org.bukkit.Bukkit;

/**
 * The one place a continuation from a worker thread is handed to the primary thread.
 *
 * <p>Inline when the caller is already on the primary thread, so a caller that was always synchronous keeps its
 * ordering and its exceptions; scheduled otherwise. Touching a live user, a connection or the world from a worker is
 * what this exists to stop, and every caller reaches it here rather than growing its own copy of the check.
 *
 * <p>No delay: a caller that needs one tick of headroom schedules that itself, because the extra tick is a decision
 * about that command and not about the thread.
 */
public final class PrimaryThread {

    private PrimaryThread() {
    }

    /**
     * Runs the task on the primary thread.
     *
     * @param ess  the plugin to schedule on when the caller is not already on the primary thread
     * @param task the work to run on the primary thread
     */
    public static void run(final IEssence ess, final Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            ess.getScheduler().runTask(ess, task);
        }
    }
}
