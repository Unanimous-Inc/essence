package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.legacy.api.events.TPARequestEvent;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandtpaall extends EssenceCommand {
    public Commandtpaall() {
        super("tpaall");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            if (sender.isPlayer()) {
                tpaAll(sender, ess.getUser(sender.getPlayer()));
                return;
            }
            throw new NotEnoughArgumentsException();
        }

        final User target = getPlayer(server, sender, args, 0);
        tpaAll(sender, target);
    }

    private void tpaAll(final CommandSource sender, final User target) {
        sender.sendTl("teleportAAll");
        boolean requested = false;
        for (final User player : ess.getOnlineUsers()) {
            if (target == player) {
                continue;
            }
            if (!player.isTeleportEnabled()) {
                continue;
            }
            // The node belongs to the player the request would move, in the world they would enter, whoever typed the
            // command: the gate used to run only when the sender was the destination player, so an operator's
            // /tpaall <player> skipped it for everyone.
            if (ess.getSettings().isWorldTeleportPermissions() && target.getWorld() != player.getWorld()
                    && !player.isAuthorized("essence.worlds." + target.getWorld().getName())) {
                continue;
            }

            try {
                final TPARequestEvent tpaEvent = new TPARequestEvent(sender, player, true);
                ess.getServer().getPluginManager().callEvent(tpaEvent);
                if (tpaEvent.isCancelled()) {
                    sender.sendTl("teleportRequestCancelled", player.getDisplayName());
                    continue;
                }
                player.requestTeleport(target, true);
                player.sendTl("teleportHereRequest", target.getDisplayName());
                player.sendTl("typeTpaccept");
                // The invitee is told how to accept and, like /tpa and /tpahere send it, how to decline.
                player.sendTl("typeTpdeny");
                if (ess.getSettings().getTpaAcceptCancellation() != 0) {
                    player.sendTl("teleportRequestTimeoutInfo", ess.getSettings().getTpaAcceptCancellation());
                }
                requested = true;
            } catch (final Exception ex) {
                ess.showError(sender, ex, getName());
            }
        }
        if (requested) {
            // /tpa and /tpahere both tell the requester how to withdraw the request; a sweep that asked at least one
            // player has requests to withdraw, and one that asked nobody has none to name.
            sender.sendTl("typeTpacancel");
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
