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

import dev.essence.core.Essence;
import dev.essence.core.UserData;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;

import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Reloads the online players' homes, and the rest of their stored record, from their userdata files.
 *
 * <p>Each file is read as a candidate first. A file the reader accepts replaces that player's record on the server
 * thread; a file it refuses leaves the player on the record they have, stays byte for byte where it is, and is named
 * with the reader's reason in one log line. Nothing here writes, renames or backs up a file: a reload is a read, so a
 * broken file must not cost anyone their homes.</p>
 */
public final class HomesReload {
    private final Essence ess;

    /**
     * Ties the reload to the plugin whose online players it reads.
     *
     * @param ess the plugin
     */
    public HomesReload(final Essence ess) {
        this.ess = ess;
    }

    /**
     * Parses and maps every online player's userdata file, leaving every running record untouched.
     *
     * @return the accepted candidates, in the order the players are online
     */
    public HomesCandidate readCandidate() {
        final List<UserDataCandidate> accepted = new ArrayList<>();
        for (final UserData data : this.onlineData()) {
            try {
                accepted.add(data.readCandidate());
            } catch (final ConfigCandidateException refused) {
                // One line naming the player and the reader's own reason: the file is not being written, so the most
                // useful thing an admin can get is which player kept the record they had and why.
                this.ess.getLogger().log(Level.WARNING, "Homes were not reloaded for " + data.getBase().getName()
                        + ": " + describe(refused));
            }
        }
        return new HomesCandidate(accepted);
    }

    /**
     * Makes every accepted candidate the record its player runs on.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many players' records moved
     */
    public ChangeCounts applyCandidate(final HomesCandidate candidate) {
        int changed = 0;
        for (final UserDataCandidate record : candidate.accepted()) {
            if (!record.movesSomething()) {
                continue;
            }
            record.data().applyCandidate(record);
            changed++;
        }
        return ChangeCounts.of(0, changed, 0);
    }

    private List<UserData> onlineData() {
        final List<UserData> data = new ArrayList<>();
        for (final Player online : this.ess.getServer().getOnlinePlayers()) {
            final UserData record = this.ess.getUser(online);
            if (record != null) {
                data.add(record);
            }
        }
        return data;
    }

    private static String describe(final ConfigCandidateException refused) {
        final StringBuilder text = new StringBuilder();
        for (final ConfigProblem problem : refused.problems()) {
            if (text.length() > 0) {
                text.append("; ");
            }
            text.append(problem.describe());
        }
        return text.toString();
    }

    /** The records one read accepted, waiting for the tick that swaps them in. */
    public static final class HomesCandidate {
        private final List<UserDataCandidate> accepted;

        private HomesCandidate(final List<UserDataCandidate> accepted) {
            this.accepted = accepted;
        }

        /**
         * The players whose files the reader accepted.
         *
         * @return the accepted candidates
         */
        public List<UserDataCandidate> accepted() {
            return this.accepted;
        }
    }
}
