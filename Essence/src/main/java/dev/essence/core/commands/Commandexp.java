package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.core.craftbukkit.SetExpFix;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import com.google.common.collect.Lists;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class Commandexp extends EssenceLoopCommand {
    public Commandexp() {
        super("exp");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final IUser user = sender.getUser();
        if (args.length == 0 || (args.length < 2 && user == null)) {
            if (user == null) {
                throw new NotEnoughArgumentsException();
            }
            showExp(sender, user);
            return;
        }

        final ExpCommands cmd;
        try {
            cmd = ExpCommands.valueOf(args[0].toUpperCase(Locale.ENGLISH));
        } catch (final Exception ex) {
            throw new NotEnoughArgumentsException(ex);
        }

        if (!cmd.hasPermission(user)) {
            user.sendTl("noAccessSubCommand", "/" + commandLabel + " " + cmd.name().toLowerCase(Locale.ENGLISH));
            throw new NoChargeException();
        }

        switch (cmd) {
            case SET: {
                if (args.length == 3 && cmd.hasOtherPermission(user)) {
                    loopOnlinePlayersConsumer(server, sender, false, true, args[1], player -> setExp(sender, player, args[2], false));
                } else if (args.length == 2 && user != null) {
                    setExp(sender, user, args[1], false);
                } else {
                    throw new NotEnoughArgumentsException();
                }
                return;
            }
            case GIVE: {
                if (args.length == 3 && cmd.hasOtherPermission(user)) {
                    loopOnlinePlayersConsumer(server, sender, false, true, args[1], player -> setExp(sender, player, args[2], true));
                } else if (args.length == 2 && user != null) {
                    setExp(sender, user, args[1], true);
                } else {
                    throw new NotEnoughArgumentsException();
                }
                return;
            }
            case TAKE: {
                if (args.length == 3 && cmd.hasOtherPermission(user)) {
                    loopOnlinePlayersConsumer(server, sender, false, true, args[1], player -> setExp(sender, player, "-" + args[2], true));
                } else if (args.length == 2 && user != null) {
                    setExp(sender, user, "-" + args[1], true);
                } else {
                    throw new NotEnoughArgumentsException();
                }
                return;
            }
            case RESET: {
                if (args.length == 2 && cmd.hasOtherPermission(user)) {
                    loopOnlinePlayersConsumer(server, sender, false, true, args[1], player -> setExp(sender, player, "0", false));
                } else if (args.length == 2 && user != null) {
                    // A named player is not the sender's to reset. Falling through reset the sender's own
                    // experience while announcing the name that was typed, so a moderator lost their own levels.
                    throw new TranslatableException("noPerm", "essence.exp.reset.others");
                } else if (user != null && args.length == 1) {
                    // Without the length guard a third argument (/exp reset Steve 5000) fell into this branch and
                    // wiped the sender's own levels while the operator was resetting another account.
                    setExp(sender, user, "0", false);
                } else {
                    throw new NotEnoughArgumentsException();
                }
                return;
            }
            case SHOW: {
                if (args.length == 2 && (user == null || user.isAuthorized("essence.exp.others"))) {
                    showExp(sender, getPlayer(server, sender, args[1]));
                } else if (args.length == 2 && user != null) {
                    // A named player's experience is not the sender's to read. Falling through printed the sender's
                    // own figure under the name that was typed, a well-formed answer about somebody else's account.
                    throw new TranslatableException("noPerm", "essence.exp.others");
                } else if (user != null && args.length == 1) {
                    // The same fall-through as the reset: a longer list printed the sender's own figure.
                    showExp(sender, user);
                } else {
                    throw new NotEnoughArgumentsException();
                }
                return;
            }
        }
        throw new NotEnoughArgumentsException(); //Should never happen but in the impossible chance it does...
    }

    private void showExp(final CommandSource sender, final IUser target) {
        sender.sendTl("exp", target.getDisplayName(), SetExpFix.getTotalExperience(target.getBase()), target.getBase().getLevel(), SetExpFix.getExpUntilNextLevel(target.getBase()));
    }

    //TODO: Limit who can give negative exp?
    private void setExp(final CommandSource sender, final IUser target, String strAmount, final boolean give) throws NotEnoughArgumentsException {
        long amount;
        strAmount = strAmount.toLowerCase(Locale.ENGLISH);
        if (strAmount.contains("l")) {
            strAmount = strAmount.replaceAll("l", "");
            int neededLevel;
            try {
                neededLevel = Integer.parseInt(strAmount);
            } catch (final NumberFormatException ex) {
                // A level that is not a number is the command's own argument refusal: the exception escaping to the
                // dispatcher logged a WARNING and filed a Sentry event for every typo.
                throw new NotEnoughArgumentsException(ex);
            }
            if (give) {
                neededLevel += target.getBase().getLevel();
            }
            amount = SetExpFix.getExpToLevel(neededLevel);
            SetExpFix.setTotalExperience(target.getBase(), 0);
        } else {
            try {
                amount = Long.parseLong(strAmount);
            } catch (final NumberFormatException ex) {
                throw new NotEnoughArgumentsException(ex);
            }
            if (amount > Integer.MAX_VALUE || amount < Integer.MIN_VALUE) {
                throw new NotEnoughArgumentsException();
            }
        }

        if (give) {
            amount += SetExpFix.getTotalExperience(target.getBase());
        }
        if (amount > Integer.MAX_VALUE) {
            amount = Integer.MAX_VALUE;
        }
        if (amount < 0L) {
            amount = 0L;
        }
        SetExpFix.setTotalExperience(target.getBase(), (int) amount);
        sender.sendTl("expSet", target.getDisplayName(), amount);
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) {
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = Lists.newArrayList("show");
            for (final ExpCommands cmd : ExpCommands.values()) {
                if (cmd.hasPermission(user)) {
                    options.add(cmd.name().toLowerCase(Locale.ENGLISH));
                }
            }
            return options;
        } else if (args.length == 2) {
            final ExpCommands cmd;
            try {
                cmd = ExpCommands.valueOf(args[0].toUpperCase(Locale.ENGLISH));
            } catch (final IllegalArgumentException e) {
                return Collections.emptyList();
            }
            if (cmd.hasOtherPermission(user)) {
                return getPlayers(user);
            }
            if (cmd.hasPermission(user) && cmd != ExpCommands.SHOW && cmd != ExpCommands.RESET) {
                final String levellessArg = args[1].toLowerCase(Locale.ENGLISH).replaceAll("l", "");
                if (NumberUtil.isInt(levellessArg)) {
                    return Lists.newArrayList(levellessArg + "l");
                }
            }
        } else if (args.length == 3 && !(args[0].equalsIgnoreCase("show") || args[0].equalsIgnoreCase("reset"))) {
            final String levellessArg = args[2].toLowerCase(Locale.ENGLISH).replaceAll("l", "");
            if (NumberUtil.isInt(levellessArg)) {
                return Lists.newArrayList(levellessArg + "l");
            }
        }
        return Collections.emptyList();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> list = new ArrayList<>();
            for (final ExpCommands cmd : ExpCommands.values()) {
                list.add(cmd.name().toLowerCase(Locale.ENGLISH));
            }
            return list;
        } else if (args.length == 2) {
            // A console has no experience of its own: every sub-command that names one reads args[1] as the player,
            // and "/exp give <amount>" is refused with the usage lines, so the second argument is always a name.
            return getPlayers(sender);
        } else if (args.length == 3 && !(args[0].equalsIgnoreCase("show") || args[0].equalsIgnoreCase("reset"))) {
            // args[1] was the player, so this is the amount setExp parses: a name here is refused as a number.
            final String levellessArg = args[2].toLowerCase(Locale.ENGLISH).replaceAll("l", "");
            if (NumberUtil.isInt(levellessArg)) {
                return Lists.newArrayList(levellessArg, levellessArg + "l");
            }
            return Lists.newArrayList("1", "10", "100", "1l", "10l", "100l");
        } else {
            return Collections.emptyList();
        }
    }

    private enum ExpCommands {
        SET,
        GIVE,
        TAKE,
        RESET,
        SHOW(false);

        private final boolean permCheck;

        ExpCommands() {
            permCheck = true;
        }

        ExpCommands(final boolean perm) {
            permCheck = perm;
        }

        boolean hasPermission(final IUser user) {
            return user == null || !permCheck || user.isAuthorized("essence.exp." + name().toLowerCase(Locale.ENGLISH));
        }

        boolean hasOtherPermission(final IUser user) {
            return user == null || user.isAuthorized("essence.exp." + name().toLowerCase(Locale.ENGLISH) + ".others");
        }
    }
}
