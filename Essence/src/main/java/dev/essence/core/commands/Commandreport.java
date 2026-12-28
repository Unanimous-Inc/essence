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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.reports.Reports;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

/** Files a report about a player for staff to review. */
public class Commandreport extends EssenceCommand {

    public Commandreport() {
        super("report");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final Reports reports = ((Essence) this.ess).getReports();
        final User reporter = this.ess.getUser(sender.getPlayer());
        final User target = getPlayer(server, sender, args, 0, true);
        if (reporter.getBase().getUniqueId().equals(target.getBase().getUniqueId())) {
            throw new TranslatableException("reportsSelf");
        }
        final long remaining = reports.cooldownRemaining(reporter.getBase().getUniqueId());
        if (remaining > 0L) {
            throw new TranslatableException("reportsCooldown",
                    DateUtil.formatDateDiff(System.currentTimeMillis() + remaining));
        }
        if (reports.waitingReportBy(reporter.getBase().getUniqueId(), target.getBase().getUniqueId()) != null) {
            throw new TranslatableException("reportsAlreadyOpen", target.getName());
        }
        final String reason = getFinalArg(args, 1).trim();
        final int maxLength = reports.maxReasonLength();
        if (reason.length() > maxLength) {
            throw new TranslatableException("reportsReasonTooLong", String.valueOf(maxLength));
        }
        final Reports.Report filed;
        try {
            filed = reports.submit(reporter.getBase().getUniqueId(), reporter.getName(), target.getBase().getUniqueId(),
                    target.getName(), reason);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("reports.yml refused a report from " + reporter.getName() + ": "
                    + refused.getMessage());
            throw new TranslatableException("reportsNotSaved");
        }
        sender.sendTl("reportsSubmitted", target.getName(), String.valueOf(filed.getId()));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
