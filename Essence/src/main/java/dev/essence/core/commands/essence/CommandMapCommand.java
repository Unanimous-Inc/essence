package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class CommandMapCommand extends EssenceTreeNode {

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.cmd");
    }

    public CommandMapCommand() {
        super("cmd", "commands");
    }

    @Override
    protected void run(CommandSource sender, String commandLabel, String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.cmd")) {
            sender.sendTl("noPerm", "essence.essence.cmd");
            return;
        }

        if (ess.getAlternativeCommandsHandler().disabledCommands().size() == 0) {
            sender.sendTl("blockListEmpty");
            return;
        }

        sender.sendTl("blockList");
        for (final Map.Entry<String, String> entry : ess.getAlternativeCommandsHandler().disabledCommands().entrySet()) {
            sender.sendMessage(entry.getKey() + " => " + entry.getValue());
        }
    }
}
