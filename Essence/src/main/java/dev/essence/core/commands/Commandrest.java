package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.Statistic;

import java.util.Collections;
import java.util.List;

public class Commandrest extends EssenceLoopCommand {
    public Commandrest() {
        super("rest");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (VersionUtil.PRE_FLATTENING) {
            sender.sendTl("unsupportedFeature");
            return;
        }
        if (args.length == 0 && !sender.isPlayer()) {
            throw new NotEnoughArgumentsException();
        }
        if (args.length > 0) {
            if (!sender.isAuthorized("essence.rest.others")) {
                // Naming a player used to be swallowed and answered by resetting the sender's own rest.
                throw new TranslatableException("noPerm", "essence.rest.others");
            }
            loopOnlinePlayers(server, sender, false, true, args[0], null);
            return;
        }
        restPlayer(sender.getUser());
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User player, final String[] args) throws PlayerExemptException {
        restPlayer(player);
        sender.sendTl("restOther", player.getDisplayName());
    }

    private void restPlayer(final IUser user) {
        user.getBase().setStatistic(Statistic.TIME_SINCE_REST, 0);
        user.sendTl("rest");
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.rest.others")) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
