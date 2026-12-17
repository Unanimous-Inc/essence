package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.reload.ConfigReloadService;
import dev.essence.core.config.reload.ReloadResult;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Reloads one configuration file, or all of them, from a candidate that was parsed and validated first.
 *
 * <p>Without an argument the command keeps its old behaviour and reloads the whole plugin. With {@code all} or a file
 * name it reloads through {@link ConfigReloadService}, which refuses a file that does not parse and names the file,
 * the line and what the parser expected, leaving the running configuration on its last good load.</p>
 */
public class ReloadCommand extends EssenceTreeNode {

    public ReloadCommand() {
        super("reload");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.reload")) {
            sender.sendTl("noPerm", "essence.essence.reload");
            return;
        }

        if (args.length == 0) {
            ess.reload();
            final ConfigProblem problem = ess.getSettings().getParseProblem();
            if (problem == null) {
                sender.sendTl("essenceReload", ess.getDescription().getVersion());
            } else {
                sender.sendTl("failedToParseConfigInPlace", ess.getSettings().getConfigFile().toString(),
                        problem.describe());
            }
            final File legacy = ess.getSettings().getUnparseableConfigBackup();
            if (legacy != null) {
                sender.sendTl("legacyConfigBackupFound", ess.getSettings().getConfigFile().toString(), legacy.getName());
            }
            return;
        }

        final ConfigReloadService service = ((Essence) ess).getConfigReload();
        final String requested = args[0].toLowerCase(Locale.ENGLISH);
        final Collection<String> ids;
        if ("all".equals(requested)) {
            ids = service.ids();
        } else if (service.knows(requested)) {
            ids = Collections.singletonList(requested);
        } else {
            sender.sendTl("reloadUnknownFile", requested, String.join(", ", service.ids()));
            return;
        }

        service.reload(ids, results -> this.report(sender, results));
    }

    private void report(final CommandSource sender, final List<ReloadResult> results) {
        for (final ReloadResult result : results) {
            switch (result.status()) {
                case QUEUED:
                    sender.sendTl("reloadFileApplied", result.id(), result.counts().summary());
                    break;
                case REFUSED:
                    for (final ConfigProblem problem : result.problems()) {
                        sender.sendTl("reloadFileRefused", result.id(), problem.describe());
                    }
                    break;
                case FAILED:
                    sender.sendTl("reloadFileFailed", result.id(), result.failure());
                    break;
                case UNKNOWN:
                default:
                    sender.sendTl("reloadUnknownFile", result.id(), String.join(", ", ((Essence) ess).getConfigReload().ids()));
                    break;
            }
        }
    }

    @Override
    protected List<String> tabComplete(final CommandSource sender, final String commandLabel, final String[] args) {
        final List<String> completions = new ArrayList<>();
        completions.add("all");
        completions.addAll(((Essence) ess).getConfigReload().ids());
        return completions;
    }
}
