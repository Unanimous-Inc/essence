package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;

public class ReloadCommand extends EssenceTreeNode {

    public ReloadCommand() {
        super("reload");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        ess.reload();
        sender.sendTl("essenceReload", ess.getDescription().getVersion());
    }
}
