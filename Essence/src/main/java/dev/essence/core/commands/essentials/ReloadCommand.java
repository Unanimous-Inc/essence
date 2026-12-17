package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;

import java.io.File;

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

        ess.reload();
        final File unparseable = ess.getSettings().getUnparseableConfigBackup();
        if (unparseable == null) {
            sender.sendTl("essenceReload", ess.getDescription().getVersion());
            return;
        }
        sender.sendTl("failedToParseConfig", ess.getSettings().getConfigFile().toString(), unparseable.toString());
    }
}
