package dev.essence.core.commands;

import dev.essence.core.ChargeException;
import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.api.IUser;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandice extends EssenceLoopCommand {
    public Commandice() {
        super("ice");
    }

    @Override
    protected void run(Server server, CommandSource sender, String commandLabel, String[] args) throws Exception {
        if (VersionUtil.getServerBukkitVersion().isLowerThan(VersionUtil.v1_17_R01)) {
            sender.sendTl("unsupportedFeature");
            return;
        }

        if (args.length == 0 && !sender.isPlayer()) {
            throw new NotEnoughArgumentsException();
        }

        if (args.length > 0) {
            if (!sender.isAuthorized("essence.ice.others")) {
                // Falling through froze the sender: a player who typed /ice SomeoneElse iced themselves and
                // was told nothing about why the target was ignored.
                throw new TranslatableException("noPerm", "essence.ice.others");
            }
            loopOnlinePlayers(server, sender, false, true, args[0], null);
            return;
        }
        //noinspection ConstantConditions
        freezePlayer(sender.getUser());
    }

    @Override
    protected void updatePlayer(Server server, CommandSource sender, User user, String[] args) throws NotEnoughArgumentsException, PlayerExemptException, ChargeException, MaxMoneyException {
        freezePlayer(user);
        sender.sendTl("iceOther", user.getDisplayName());
    }

    private void freezePlayer(final IUser user) {
        user.getBase().setFreezeTicks(user.getBase().getMaxFreezeTicks());
        user.sendTl("ice");
    }

    @Override
    protected List<String> getTabCompleteOptions(Server server, CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.ice.others")) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
