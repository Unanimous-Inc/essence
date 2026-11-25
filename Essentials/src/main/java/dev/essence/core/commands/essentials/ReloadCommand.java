package dev.essence.core.commands.essentials;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssentialsTreeNode;

public class ReloadCommand extends EssentialsTreeNode {

    public ReloadCommand() {
        super("reload");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        ess.reload();
        sender.sendTl("essentialsReload", ess.getDescription().getVersion());
    }
}
