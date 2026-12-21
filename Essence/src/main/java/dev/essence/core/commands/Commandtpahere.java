package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.TPARequestEvent;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandtpahere extends EssenceCommand {
    public Commandtpahere() {
        super("tpahere");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final User player = getPlayer(server, user, args, 0);
        if (user.getName().equalsIgnoreCase(player.getName())) {
            throw new NotEnoughArgumentsException();
        }
        if (!player.isAuthorized("essence.tpaccept")) {
            throw new TranslatableException("teleportNoAcceptPermission", player.getDisplayName());
        }
        if (!player.isTeleportEnabled()) {
            throw new TranslatableException("teleportDisabled", player.getDisplayName());
        }
        if (user.getWorld() != player.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !player.isAuthorized("essence.worlds." + user.getWorld().getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + user.getWorld().getName());
        }

        // Don't let sender request teleport twice to the same player.
        if (player.hasOutstandingTpaRequest(user.getName(), true)) {
            throw new TranslatableException("requestSentAlready", player.getDisplayName());
        }

        // Nothing is requested from a player who ignores the sender, so the sender is not told a request was sent:
        // this is the shape /tpa was fixed to, and the ignore check here used to wrap only the request itself, which
        // left "request sent" and "type /tpacancel" going out for a request that was never made.
        if (player.isIgnoredPlayer(user)) {
            throw new TranslatableException("tradeIgnored");
        }

        final TPARequestEvent tpaEvent = new TPARequestEvent(user.getSource(), player, true);
        ess.getServer().getPluginManager().callEvent(tpaEvent);
        if (tpaEvent.isCancelled()) {
            throw new TranslatableException("teleportRequestCancelled", player.getDisplayName());
        }
        player.requestTeleport(user, true);
        player.sendTl("teleportHereRequest", user.getDisplayName());
        player.sendTl("typeTpaccept");
        player.sendTl("typeTpdeny");
        if (ess.getSettings().getTpaAcceptCancellation() != 0) {
            player.sendTl("teleportRequestTimeoutInfo", ess.getSettings().getTpaAcceptCancellation());
        }
        user.sendTl("requestSent", player.getDisplayName());
        user.sendTl("typeTpacancel");
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }
}
