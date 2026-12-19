package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Jails;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.FloatUtil;
import dev.essence.core.utils.NumberUtil;
import com.google.common.collect.Lists;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class CleanupCommand extends EssenceTreeNode {

    public CleanupCommand() {
        super("cleanup");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.cleanup")) {
            sender.sendTl("noPerm", "essence.essence.cleanup");
            return;
        }

        if (args.length < 1 || !NumberUtil.isInt(args[0])) {
            sender.sendMessage("This sub-command will delete users who haven't logged in in the last <days> days.");
            sender.sendMessage("Optional parameters define the minimum amount required to prevent deletion.");
            sender.sendMessage("Unless you define larger default values, this command will ignore people who have more than 0 money/homes.");
            sender.sendMessage("/" + commandLabel + " cleanup <days> [money] [homes]");
            return;
        }

        sender.sendTl("cleaning");

        final long daysArg = Long.parseLong(args[0]);
        final double moneyArg = args.length >= 2 ? FloatUtil.parseDouble(args[1].replaceAll("[^0-9.]", "")) : 0;
        final int homesArg = args.length >= 3 && NumberUtil.isInt(args[2]) ? Integer.parseInt(args[2]) : 0;

        ess.runTaskAsynchronously(() -> {
            final long currTime = System.currentTimeMillis();
            for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                final User user = ess.getUsers().loadUncachedUser(u);
                if (user == null) {
                    continue;
                }

                // A record with no login at all reads as the oldest last-seen there is, rather than as something to
                // write: the scan used to stamp currTime onto it, which skipped the account on this run and on every
                // run after it, so the one write it made guaranteed the account could never be cleaned. An account
                // nobody can date is exactly what this command is for, and the money and home thresholds below still
                // keep anything with something to lose.
                long lastLog = user.getLastLogout();
                if (lastLog == 0) {
                    lastLog = user.getLastLogin();
                }

                if (user.isNPC()) {
                    continue;
                }

                // A record in use right now is not a cleanup candidate, whatever it says about the last session. An
                // online player's file still carries the logout time of the session before, and a player in their first
                // session has no timestamp at all - which the rule above reads as the oldest last-seen there is. Either
                // way the scan would delete the file from under someone standing in the world, and UserData#reset drops
                // the cache entry with it, so the instance they keep playing on writes a ghost record back when they
                // leave. The server is asked by UUID; a name can have been changed since the record was made.
                if (ess.getServer().getPlayer(u) != null) {
                    continue;
                }

                final long timeDiff = currTime - lastLog;
                final long milliDays = daysArg * 24L * 60L * 60L * 1000L;
                final int homeCount = user.getHomes().size();
                final double moneyCount = user.getMoney().doubleValue();

                if (timeDiff < milliDays || homeCount > homesArg || moneyCount > moneyArg) {
                    continue;
                }

                if (ess.getSettings().isDebug()) {
                    ess.getLogger().info("Deleting user: " + user.getName() + " Money: " + moneyCount + " Homes: " + homeCount + " Last seen: " + DateUtil.formatDateDiff(lastLog));
                }

                user.reset();
            }
            // The scan runs here; the reply is a send to a connection, so it belongs on the primary thread.
            // Jails#runOnPrimaryThread is the same seam EssenceCommand#sendOnPrimaryThread is, and this node is not
            // an EssenceCommand; the two should collapse into one helper rather than grow a third copy.
            Jails.runOnPrimaryThread(ess, () -> sender.sendTl("cleaned"));
        });
    }

    @Override
    protected List<String> tabComplete(CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            return EssenceCommand.COMMON_DURATIONS;
        } else if (args.length == 2 || args.length == 3) {
            return Lists.newArrayList("-1", "0");
        }

        return Collections.emptyList();
    }
}
