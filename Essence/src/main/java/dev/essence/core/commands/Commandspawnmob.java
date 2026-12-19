package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Mob;
import dev.essence.core.SpawnMob;
import dev.essence.core.User;
import dev.essence.core.utils.StringUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandspawnmob extends EssenceCommand {
    public Commandspawnmob() {
        super("spawnmob");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException(user.playerTl("mobsAvailable", StringUtil.joinList(Mob.getMobList())));
        }

        final List<String> mobParts = SpawnMob.mobParts(args[0]);
        final List<String> mobData = SpawnMob.mobData(args[0]);

        int mobCount = 1;
        if (args.length >= 2) {
            try {
                mobCount = Integer.parseInt(args[1]);
            } catch (final NumberFormatException ex) {
                // A count that is not a number is the command's own argument refusal: the exception escaping to the
                // dispatcher logged a WARNING and filed a Sentry event for every typo.
                throw new NotEnoughArgumentsException(ex);
            }
        }

        if (mobCount < 1) {
            // A count below one runs the spawn loop zero times, so the reply named a spawn the world never got.
            throw new NotEnoughArgumentsException();
        }

        if (mobParts.size() > 1 && !user.isAuthorized("essence.spawnmob.stack")) {
            throw new TranslatableException("cannotStackMob");
        }

        if (args.length >= 3) {
            SpawnMob.spawnmob(ess, server, user.getSource(), getPlayer(ess.getServer(), user, args, 2), mobParts, mobData, mobCount);
            return;
        }

        SpawnMob.spawnmob(ess, server, user, mobParts, mobData, mobCount);
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 3) {
            throw new NotEnoughArgumentsException(sender.tl("mobsAvailable", StringUtil.joinList(Mob.getMobList())));
        }

        final List<String> mobParts = SpawnMob.mobParts(args[0]);
        final List<String> mobData = SpawnMob.mobData(args[0]);

        final int mobCount;
        try {
            mobCount = Integer.parseInt(args[1]);
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }
        if (mobCount < 1) {
            throw new NotEnoughArgumentsException();
        }
        SpawnMob.spawnmob(ess, server, sender, getPlayer(ess.getServer(), args, 2, true, false), mobParts, mobData, mobCount);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return Lists.newArrayList(Mob.getMobList());
        } else {
            return Collections.emptyList();
        }
    }
}
