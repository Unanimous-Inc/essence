package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.config.reload.ConfigReloadService;
import dev.essence.core.config.reload.ReloadReport;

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

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.reload");
    }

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
            final List<String> failed = ((Essence) ess).getReloadFailures();
            final String restartRequired = ((Essence) ess).getRestartRequiredNote();
            final ConfigProblem problem = ess.getSettings().getParseProblem();
            if (!failed.isEmpty()) {
                sender.sendTl("essenceReloadIncomplete", String.join(", ", failed));
            } else if (restartRequired != null) {
                // A value the reload read and cannot apply is not a failed store, so it must not borrow the
                // incomplete wording: it says what the server is running and what the file asks for, and the
                // 'reloaded' line stays unsent because that is the claim the operator would act on.
                sender.sendMessage(restartRequired);
            } else if (problem == null) {
                sender.sendTl("essenceReload", ess.getDescription().getVersion());
            }
            if (problem != null) {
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

        service.reload(ids, results -> ReloadReport.send(sender, results, service.ids()));
    }

    @Override
    protected List<String> tabComplete(final CommandSource sender, final String commandLabel, final String[] args) {
        final List<String> completions = new ArrayList<>();
        completions.add("all");
        completions.addAll(((Essence) ess).getConfigReload().ids());
        return completions;
    }
}
