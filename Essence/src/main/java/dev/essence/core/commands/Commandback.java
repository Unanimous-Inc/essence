package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.List;

public class Commandback extends EssenceCommand {
    public Commandback() {
        super("back");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final CommandSource sender = user.getSource();
        if (args.length > 0) {
            if (!user.isAuthorized("essence.back.others")) {
                // Falling through teleported the sender: the name was discarded and the player who typed it went back
                // to their own last location, charged for it, or was told they had none.
                throw new TranslatableException("noPerm", "essence.back.others");
            }
            parseOthers(server, sender, args, commandLabel);
            return;
        }

        teleportBack(sender, user, commandLabel);
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        parseOthers(server, sender, args, commandLabel);
    }

    private void parseOthers(final Server server, final CommandSource sender, final String[] args, final String commandLabel) throws Exception {
        final User player = getPlayer(server, args, 0, true, false);
        sender.sendTl("backOther", player.getName());
        teleportBack(sender, player, commandLabel);
    }

    private void teleportBack(final CommandSource sender, final User user, final String commandLabel) throws Exception {
        if (user.getLastLocation() == null) {
            throw new TranslatableException("noLocationFound");
        }

        final String lastWorldName = user.getLastLocation().getWorld().getName();

        // The node belongs to the player who would move, so the gate is asked whoever typed the command: a console
        // /back <player> used to skip it along with the operator's own node.
        if (user.getWorld() != user.getLastLocation().getWorld() && this.ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + lastWorldName)) {
            throw new TranslatableException("noPerm", "essence.worlds." + lastWorldName);
        }

        User requester = null;
        if (sender.isPlayer()) {
            requester = ess.getUser(sender.getPlayer());

            if (!requester.isAuthorized("essence.back.into." + lastWorldName)) {
                throw new TranslatableException("noPerm", "essence.back.into." + lastWorldName);
            }
        }

        final CompletableFuture<Boolean> future = getNewTeleportFuture(user, sender, commandLabel);
        if (!sender.equals(user.getSource())) {
            // The teleportee reads teleportRefused from the future; the operator who typed /back <player> has
            // nothing else telling them the move was refused, only the announcement that it was attempted.
            future.thenAccept(success -> {
                if (!success) {
                    this.sendOnPrimaryThread(() -> sender.sendTl("teleportRefused"));
                }
            });
        }

        if (requester == null) {
            user.getAsyncTeleport().back(null, null, future);
        } else if (!requester.equals(user)) {
            final Trade charge = new Trade(this.getName(), this.ess);
            charge.isAffordableFor(requester);
            user.getAsyncTeleport().back(requester, charge, future);
        } else {
            final Trade charge = new Trade(this.getName(), this.ess);
            charge.isAffordableFor(user);
            user.getAsyncTeleport().back(charge, future);
        }
        MetricsAccess.increment(ess, MetricsCatalog.TELEPORT_PREFIX + "back");
        throw new NoChargeException();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (user.isAuthorized("essence.back.others") && args.length == 1) {
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }
}
