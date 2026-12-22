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
package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.commands.WarpNotFoundException;

import java.util.Collections;
import java.util.List;

/**
 * Reports configuration the plugin is silently tolerating, one actionable line per finding.
 *
 * <p>Each check reads the fact the plugin already holds and names what it will cost the player who trusts the file.
 * The count ends the run, and a clean configuration answers with one line, because a command that says nothing is
 * indistinguishable from a command that is broken.</p>
 */
public class DoctorCommand extends EssenceTreeNode {

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.doctor");
    }

    public DoctorCommand() {
        super("doctor");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.doctor")) {
            sender.sendTl("noPerm", "essence.essence.doctor");
            return;
        }

        int checks = 0;
        int findings = 0;

        checks++;
        findings += this.checkWarps(sender);

        if (findings == 0) {
            sender.sendTl("doctorClean", String.valueOf(checks), checks == 1 ? "" : "s");
            return;
        }
        sender.sendTl("doctorSummary", String.valueOf(findings), String.valueOf(checks));
    }

    /**
     * Reports every warp whose world is not loaded, and answers how many it found.
     *
     * <p>Such a warp is listed by {@code /warp} and refuses the moment a player asks for it, which reads to the player
     * as a warp that does not exist at all.</p>
     *
     * @param sender the console or player to answer
     * @return the number of findings this check reported
     */
    private int checkWarps(final CommandSource sender) {
        int findings = 0;
        for (final String warp : ess.getWarps().getList()) {
            if (this.resolves(warp)) {
                continue;
            }
            final String world = ess.getWarps().getWarpWorld(warp);
            sender.sendTl("doctorWarpWorldMissing", warp, world == null || world.isEmpty() ? "-" : world);
            findings++;
        }
        return findings;
    }

    /** Answers whether the warp's recorded location resolves, which is what {@code /warp} needs and the file may not. */
    private boolean resolves(final String warp) {
        try {
            ess.getWarps().getWarp(warp);
            return true;
        } catch (final WarpNotFoundException notSetUp) {
            return false;
        }
    }

    @Override
    protected List<String> tabComplete(final CommandSource sender, final String commandLabel, final String[] args) {
        return Collections.emptyList();
    }
}
