package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class DebugCommand extends EssenceTreeNode {

    @Override
    public String usageArguments() {
        return "[on|off]";
    }

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.debug");
    }

    public DebugCommand() {
        super("debug", "verbose");
    }

    @Override
    protected void run(CommandSource sender, String commandLabel, String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.debug")) {
            sender.sendTl("noPerm", "essence.essence.debug");
            return;
        }

        final boolean newDebugState;

        if (args.length > 0) {
            if (args[0].equalsIgnoreCase("on") || args[0].equalsIgnoreCase("true")) {
                newDebugState = true;
            } else if (args[0].equalsIgnoreCase("off") || args[0].equalsIgnoreCase("false")) {
                newDebugState = false;
            } else {
                newDebugState = !ess.getSettings().isDebug();
            }
        } else {
            newDebugState = !ess.getSettings().isDebug();
        }

        ess.getSettings().setDebug(newDebugState);
        sender.sendMessage("Essence " + ess.getDescription().getVersion() + " debug mode " + (ess.getSettings().isDebug() ? "enabled" : "disabled"));
    }

    @Override
    protected List<String> tabComplete(CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            return Arrays.asList("on", "off");
        }
        return Collections.emptyList();
    }
}
