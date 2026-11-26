package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IEssenceModule;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;

import java.util.List;
import java.util.Map;

public interface IEssenceCommand {
    String getName();

    Map<String, String> getUsageStrings();

    void run(Server server, User user, String commandLabel, Command cmd, String[] args) throws Exception;

    void run(Server server, CommandSource sender, String commandLabel, Command cmd, String[] args) throws Exception;

    List<String> tabComplete(Server server, User user, String commandLabel, Command cmd, String[] args);

    List<String> tabComplete(Server server, CommandSource sender, String commandLabel, Command cmd, String[] args);

    void setEssence(IEssence ess);

    void setEssenceModule(IEssenceModule module);

    void showError(CommandSender sender, Throwable throwable, String commandLabel);
}
