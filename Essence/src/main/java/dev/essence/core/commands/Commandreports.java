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
import dev.essence.core.reports.Reports;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The staff report queue: list, inspect, claim, close and dismiss reports filed with {@code /report}.
 *
 * <p>A report is shown only to staff holding the node of the status it stands in
 * ({@code essence.reports.view.open}, {@code .claimed}, {@code .closed}, {@code .dismissed}), or the base
 * {@code essence.reports.view} that covers them all. A report outside a staff member's visibility is answered
 * exactly like one that does not exist, so the queue never confirms a report it will not show.</p>
 */
public class Commandreports extends EssenceCommand {

    public Commandreports() {
        super("reports");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Reports reports = ((Essence) this.ess).getReports();
        final String action = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ENGLISH);
        if ("list".equals(action)) {
            list(reports, sender, args);
            return;
        }
        if ("info".equals(action) || "claim".equals(action) || "close".equals(action) || "dismiss".equals(action)) {
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final int id = reportId(args[1]);
            final Reports.Report report = visible(reports, sender, id);
            if ("info".equals(action)) {
                info(sender, report);
                return;
            }
            require(sender, "essence.reports.manage");
            if ("claim".equals(action)) {
                claim(reports, sender, report);
            } else {
                resolve(reports, sender, report, "close".equals(action) ? Reports.Status.CLOSED : Reports.Status.DISMISSED);
            }
            return;
        }
        throw new NotEnoughArgumentsException();
    }

    private static void list(final Reports reports, final CommandSource sender, final String[] args) throws TranslatableException {
        require(sender, "essence.reports.list");
        Reports.Status filter = null;
        if (args.length >= 2) {
            for (final Reports.Status status : Reports.Status.values()) {
                if (status.id().equalsIgnoreCase(args[1])) {
                    filter = status;
                    break;
                }
            }
            if (filter == null) {
                throw new TranslatableException("reportsUnknownStatus", args[1]);
            }
        }
        final List<Reports.Report> visible = reports.visible(allowedStatuses(sender));
        final List<Reports.Report> shown = new ArrayList<>();
        for (final Reports.Report report : visible) {
            if (filter == null || report.getStatus() == filter) {
                shown.add(report);
            }
        }
        if (shown.isEmpty()) {
            sender.sendTl("reportsListEmpty");
            return;
        }
        sender.sendTl("reportsListHeader", String.valueOf(shown.size()));
        for (final Reports.Report report : shown) {
            sender.sendTl("reportsListEntry", String.valueOf(report.getId()), report.getTargetName(),
                    report.getReporterName(), report.getStatus().id(),
                    DateUtil.formatDateDiff(report.getCreated()));
        }
    }

    private static void info(final CommandSource sender, final Reports.Report report) {
        sender.sendTl("reportsInfoHeader", String.valueOf(report.getId()));
        sender.sendTl("reportsInfoReporter", report.getReporterName());
        sender.sendTl("reportsInfoTarget", report.getTargetName());
        sender.sendTl("reportsInfoReason", report.getReason());
        sender.sendTl("reportsInfoStatus", report.getStatus().id());
        if (!report.getHandler().isEmpty()) {
            sender.sendTl("reportsInfoHandler", report.getHandler());
        }
    }

    private void claim(final Reports reports, final CommandSource sender, final Reports.Report report) throws TranslatableException {
        if (report.getStatus() == Reports.Status.CLAIMED) {
            if (report.getHandler().equalsIgnoreCase(sender.getSender().getName())) {
                sender.sendTl("reportsClaimed", String.valueOf(report.getId()));
                return;
            }
            throw new TranslatableException("reportsAlreadyClaimed", String.valueOf(report.getId()), report.getHandler());
        }
        if (!report.getStatus().isWaiting()) {
            throw new TranslatableException("reportsResolved", String.valueOf(report.getId()), report.getStatus().id());
        }
        store(reports, report.getId(), Reports.Status.CLAIMED, sender.getSender().getName());
        sender.sendTl("reportsClaimed", String.valueOf(report.getId()));
    }

    private void resolve(final Reports reports, final CommandSource sender, final Reports.Report report,
                         final Reports.Status status) throws TranslatableException {
        if (!report.getStatus().isWaiting()) {
            throw new TranslatableException("reportsResolved", String.valueOf(report.getId()), report.getStatus().id());
        }
        store(reports, report.getId(), status, sender.getSender().getName());
        sender.sendTl(status == Reports.Status.CLOSED ? "reportsClosed" : "reportsDismissed",
                String.valueOf(report.getId()));
    }

    private static void store(final Reports reports, final int id, final Reports.Status status, final String handler)
            throws TranslatableException {
        try {
            reports.setStatus(id, status, handler);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("reports.yml refused the move of report " + id + ": "
                    + refused.getMessage());
            throw new TranslatableException("reportsNotSaved");
        }
    }

    private static Reports.Report visible(final Reports reports, final CommandSource sender, final int id)
            throws TranslatableException {
        final Reports.Report report = reports.get(id);
        if (report == null) {
            throw new TranslatableException("reportsNoSuchReport");
        }
        if (!allowedStatuses(sender).contains(report.getStatus())) {
            throw new TranslatableException("reportsNoSuchReport");
        }
        return report;
    }

    /**
     * The statuses this staff member may see: every status when they hold {@code essence.reports.view}, otherwise
     * only the ones whose {@code essence.reports.view.<status>} node they hold.
     */
    private static List<Reports.Status> allowedStatuses(final CommandSource sender) {
        final List<Reports.Status> allowed = new ArrayList<>();
        if (sender.isAuthorized("essence.reports.view")) {
            for (final Reports.Status status : Reports.Status.values()) {
                allowed.add(status);
            }
            return allowed;
        }
        for (final Reports.Status status : Reports.Status.values()) {
            if (sender.isAuthorized("essence.reports.view." + status.id())) {
                allowed.add(status);
            }
        }
        return allowed;
    }

    private static int reportId(final String argument) throws TranslatableException {
        try {
            return Integer.parseInt(argument.startsWith("#") ? argument.substring(1) : argument);
        } catch (final NumberFormatException notAnId) {
            throw new TranslatableException("reportsNoSuchReport");
        }
    }

    private static void require(final CommandSource sender, final String node) throws TranslatableException {
        if (!sender.isAuthorized(node)) {
            throw new TranslatableException("noPerm", node);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> actions = new ArrayList<>();
            if (sender.isAuthorized("essence.reports.list")) {
                actions.add("list");
            }
            if (sender.isAuthorized("essence.reports.view")) {
                actions.add("info");
            }
            if (sender.isAuthorized("essence.reports.manage")) {
                actions.add("claim");
                actions.add("close");
                actions.add("dismiss");
            }
            return actions;
        }
        if (args.length == 2 && "list".equalsIgnoreCase(args[0])) {
            final List<String> statuses = new ArrayList<>();
            for (final Reports.Status status : allowedStatuses(sender)) {
                statuses.add(status.id());
            }
            return statuses;
        }
        if (args.length == 2 && !"list".equalsIgnoreCase(args[0])) {
            final Reports reports = ((Essence) this.ess).getReports();
            final List<String> ids = new ArrayList<>();
            for (final Reports.Report report : reports.visible(allowedStatuses(sender))) {
                ids.add(String.valueOf(report.getId()));
            }
            return ids;
        }
        return Collections.emptyList();
    }
}
