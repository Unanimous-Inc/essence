package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ConfigReloadReport;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class ReloadCommand extends EssenceTreeNode {

    /** The node new grants use; the command itself prints it. */
    private static final String PERMISSION = "essence.reload";
    /** The node every grant saved before this command took a file argument names. */
    private static final String LEGACY_PERMISSION = "essence.essence.reload";
    private static final String ALL = "all";

    public ReloadCommand() {
        super("reload");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized(PERMISSION) && !sender.isAuthorized(LEGACY_PERMISSION)) {
            sender.sendTl("noPerm", PERMISSION);
            return;
        }

        final Collection<String> requested = args.length == 0 || ALL.equalsIgnoreCase(args[0])
                ? null
                : Collections.singletonList(args[0]);
        this.report(sender, ((Essence) ess).reloadConfigs(requested));
    }

    @Override
    protected List<String> tabComplete(final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length != 1) {
            return Collections.emptyList();
        }
        final String prefix = args[0].toLowerCase(Locale.ENGLISH);
        final List<String> options = new ArrayList<>();
        if (ALL.startsWith(prefix)) {
            options.add(ALL);
        }
        for (final String id : ((Essence) ess).getReloader().getIds()) {
            if (id.toLowerCase(Locale.ENGLISH).startsWith(prefix)) {
                options.add(id);
            }
        }
        return options;
    }

    private void report(final CommandSource sender, final ConfigReloadReport report) {
        if (report.isUnknownFile()) {
            sender.sendTl("essenceReloadUnknownFile", report.getUnknownFile(), String.join(", ", report.getKnownFiles()));
            return;
        }
        if (report.isAborted()) {
            sender.sendTl("essenceReloadRefused", this.describe(sender, report.getAbort()));
            return;
        }
        sender.sendTl("essenceReload", ess.getDescription().getVersion());
        for (final ConfigReloadReport.FileReport file : report.getFiles()) {
            sender.sendTl("essenceReloadFile", file.getLabel(), this.summary(sender, file));
        }
    }

    private String summary(final CommandSource sender, final ConfigReloadReport.FileReport file) {
        switch (file.getState()) {
            case SKIPPED:
                return sender.tl("essenceReloadFileSkipped");
            case FAILED:
                return sender.tl("essenceReloadFileFailed", file.getRefusal() == null
                        ? file.getError()
                        : this.describe(sender, file.getRefusal()));
            default:
                if (!file.isCounted()) {
                    return sender.tl("essenceReloadFileReloaded");
                }
                if (file.isUnchanged()) {
                    return sender.tl("essenceReloadFileUnchanged");
                }
                return sender.tl("essenceReloadFileCounts", file.getTotal(), file.getAdded(), file.getRemoved(),
                        file.getChanged());
        }
    }

    private String describe(final CommandSource sender, final EssenceConfiguration.ParseFailure failure) {
        final String file = failure.getFile() == null ? "" : failure.getFile().getName();
        return failure.hasLine()
                ? sender.tl("essenceReloadFailure", file, String.valueOf(failure.getLine()), failure.getExpectation())
                : sender.tl("essenceReloadFailureWithoutLine", file, failure.getExpectation());
    }
}
