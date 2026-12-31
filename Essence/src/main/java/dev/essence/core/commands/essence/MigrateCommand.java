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
import dev.essence.core.Essence;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.migration.EssentialsMigration;
import dev.essence.core.migration.EssentialsMigration.Counts;
import dev.essence.core.migration.EssentialsMigration.Refusal;
import dev.essence.core.migration.EssentialsMigration.Report;
import dev.essence.core.migration.EssentialsMigration.Subsystem;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Imports an existing EssentialsX install, one step and one report, with a dry run that writes nothing.
 *
 * <p>{@code /essence migrate essentials} reads {@code plugins/Essentials} beside this plugin's own data folder, or the
 * folder {@code --from} names, and merges it into the running stores: config values, kits, warps, jail cells, item
 * prices and every player record. It prints one line per subsystem with the values it created, updated, left alone and
 * refused, then the refusals themselves, and writes the whole list to {@code migration-report.txt} so a value that had
 * no home here can be read later instead of having to be remembered from a wall of chat.</p>
 *
 * <p>{@code --dry-run} walks the same code with every write suppressed: the counts it prints are the counts the real
 * run produces. The real run is safe to repeat - a value it already carried over is left byte-identical - and it backs
 * up every file it overwrites under {@code migration-backups/} before touching it.</p>
 */
public final class MigrateCommand extends EssenceTreeNode {

    private static final String NODE = "essence.essence.migrate";
    private static final String ESSENTIALS = "essentials";
    private static final String DRY_RUN = "--dry-run";
    private static final String FROM = "--from";
    /** Refusal lines shown in chat; the rest are only in the report file and the log. */
    private static final int SHOWN_REFUSALS = 10;

    public MigrateCommand() {
        super("migrate");
    }

    @Override
    public String usageArguments() {
        return "essentials [--dry-run] [--from <folder>]";
    }

    @Override
    protected List<String> permissions() {
        return Collections.singletonList(NODE);
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) {
        if (!sender.isAuthorized(NODE)) {
            sender.sendTl("noPerm", NODE);
            return;
        }
        String kind = null;
        String path = null;
        boolean dryRun = false;
        for (int index = 0; index < args.length; index++) {
            final String arg = args[index];
            if (DRY_RUN.equalsIgnoreCase(arg) || "dry-run".equalsIgnoreCase(arg)) {
                dryRun = true;
                continue;
            }
            if (FROM.equalsIgnoreCase(arg)) {
                // The folder is every word after --from that is not another flag, so a path with a space in it
                // survives an argument split that knows nothing about quoting, and the flags may come in any order.
                final List<String> words = new ArrayList<>();
                for (int rest = index + 1; rest < args.length; rest++) {
                    if (DRY_RUN.equalsIgnoreCase(args[rest]) || "dry-run".equalsIgnoreCase(args[rest])) {
                        dryRun = true;
                        continue;
                    }
                    words.add(args[rest]);
                }
                if (words.isEmpty()) {
                    sender.sendTl("essenceMigrateUsage", commandLabel);
                    return;
                }
                path = String.join(" ", words);
                break;
            }
            if (kind == null) {
                kind = arg.toLowerCase(Locale.ROOT);
                continue;
            }
            sender.sendTl("essenceMigrateUsage", commandLabel);
            return;
        }
        if (kind == null || !ESSENTIALS.equals(kind)) {
            sender.sendTl("essenceMigrateUsage", commandLabel);
            return;
        }
        final File source = path == null ? this.defaultSource() : new File(path);
        final String whyNot = EssentialsMigration.whyNotEssentials(source);
        if (whyNot != null) {
            sender.sendTl("essenceMigrateSourceRefused", source.toString(), whyNot);
            return;
        }
        sender.sendTl("essenceMigrateStarted", source.toString(), dryRun
                ? sender.tl("essenceMigrateDryRun")
                : sender.tl("essenceMigrateWriting", this.ess.getDataFolder().toString()));

        final Report report = new EssentialsMigration(this.ess).run(source, dryRun);
        for (final Subsystem subsystem : Subsystem.values()) {
            final Counts counts = report.counts(subsystem);
            sender.sendTl("essenceMigrateSubsystem", subsystem.label(),
                    Integer.toString(counts.created()), Integer.toString(counts.updated()),
                    Integer.toString(counts.unchanged()), Integer.toString(counts.refused()));
        }
        final List<Refusal> refusals = new ArrayList<>(report.refusals());
        final int shown = Math.min(refusals.size(), SHOWN_REFUSALS);
        for (int index = 0; index < shown; index++) {
            sender.sendTl("essenceMigrateRefusedLine", refusals.get(index).line());
        }
        if (refusals.size() > shown) {
            sender.sendTl("essenceMigrateMoreRefused", Integer.toString(refusals.size() - shown),
                    report.reportFile() == null ? "the console log" : report.reportFile().toString());
        }
        for (final Refusal refusal : refusals) {
            Essence.getWrappedLogger().info("[migrate] " + refusal.line());
        }
        if (report.backedUp() > 0) {
            sender.sendTl("essenceMigrateBackups", Integer.toString(report.backedUp()),
                    String.valueOf(report.backupFolder()));
        }
        if (dryRun) {
            sender.sendTl("essenceMigrateDryRunDone", commandLabel);
            return;
        }
        sender.sendTl("essenceMigrateDone", Integer.toString(report.counts(Subsystem.CONFIG).created()
                        + report.counts(Subsystem.KITS).created() + report.counts(Subsystem.WARPS).created()
                        + report.counts(Subsystem.SPAWNS).created() + report.counts(Subsystem.JAILS).created()
                        + report.counts(Subsystem.WORTH).created() + report.counts(Subsystem.PLAYERS).created()
                        + report.counts(Subsystem.TEXT).created() + report.counts(Subsystem.ITEMS).created()),
                Integer.toString(report.counts(Subsystem.CONFIG).updated() + report.counts(Subsystem.KITS).updated()
                        + report.counts(Subsystem.WARPS).updated() + report.counts(Subsystem.SPAWNS).updated()
                        + report.counts(Subsystem.JAILS).updated() + report.counts(Subsystem.WORTH).updated()
                        + report.counts(Subsystem.PLAYERS).updated() + report.counts(Subsystem.TEXT).updated()
                        + report.counts(Subsystem.ITEMS).updated()),
                Integer.toString(refusals.size()),
                report.reportFile() == null ? sender.tl("essenceMigrateNoReport") : report.reportFile().toString(),
                commandLabel);
    }

    /** {@code plugins/Essentials}, the folder an install has beside this plugin's own. */
    private File defaultSource() {
        final File dataFolder = this.ess.getDataFolder();
        final File parent = dataFolder.getParentFile();
        return new File(parent == null ? dataFolder : parent, "Essentials");
    }

    @Override
    protected List<String> tabComplete(final CommandSource sender, final String commandLabel, final String[] args) {
        final List<String> completions = new ArrayList<>();
        completions.add(ESSENTIALS);
        completions.add(DRY_RUN);
        completions.add(FROM);
        return completions;
    }
}
