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

import dev.essence.core.CommandSource;
import dev.essence.core.config.ConfigProblem;

import java.util.List;

/**
 * Reports what a reload did, in the same words wherever it was asked for.
 *
 * <p>A file that reloaded reports what moved, a refused file reports every reason it was refused, and a name no file
 * has lists the files that exist. The command and the menu both send this, so an admin who learns to read one already
 * knows how to read the other.</p>
 */
public final class ReloadReport {

    private ReloadReport() {
    }

    /**
     * Sends one line per outcome, in the order the files were asked for.
     *
     * @param sender where the report goes
     * @param results what each file's reload found
     * @param known the file names a reload accepts, for a name that matches none
     */
    public static void send(final CommandSource sender, final List<ReloadResult> results, final List<String> known) {
        for (final ReloadResult result : results) {
            send(sender, result, known);
        }
    }

    private static void send(final CommandSource sender, final ReloadResult result, final List<String> known) {
        switch (result.status()) {
            case QUEUED:
                sender.sendTl("reloadFileApplied", result.id(), result.counts().summary());
                return;
            case REFUSED:
                for (final ConfigProblem problem : result.problems()) {
                    sender.sendTl("reloadFileRefused", result.id(), problem.describe());
                }
                return;
            case FAILED:
                sender.sendTl("reloadFileFailed", result.id(), result.failure());
                return;
            default:
                sender.sendTl("reloadUnknownFile", result.id(), String.join(", ", known));
                return;
        }
    }
}
