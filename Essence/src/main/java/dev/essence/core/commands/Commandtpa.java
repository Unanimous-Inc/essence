package dev.essence.core.commands;

import dev.essence.core.AsyncTeleport;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.TPARequestEvent;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtpa extends EssenceCommand {
    public Commandtpa() {
        super("tpa");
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
        if (user.getWorld() != player.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + player.getWorld().getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + player.getWorld().getName());
        }

        // Don't let sender request teleport twice to the same player.
        if (player.hasOutstandingTpaRequest(user.getName(), false)) {
            throw new TranslatableException("requestSentAlready", player.getDisplayName());
        }

        // Nothing is requested from a player who ignores the sender, so the sender is not told a request was sent:
        // the ignore check used to wrap only the request itself, and "request sent" went out for one that never
        // existed.
        if (player.isIgnoredPlayer(user)) {
            throw new TranslatableException("tradeIgnored");
        }

        if (player.isAutoTeleportEnabled()) {
            final Trade charge = new Trade(this.getName(), ess);
            final AsyncTeleport teleport = user.getAsyncTeleport();
            teleport.setTpType(AsyncTeleport.TeleportType.TPA);
            final CompletableFuture<Boolean> future = getNewExceptionFuture(user.getSource(), commandLabel);
            teleport.teleport(player.getBase(), charge, PlayerTeleportEvent.TeleportCause.COMMAND, future);
            // The teleport already told the sender it was teleporting, so a refusal owes them the other half: it
            // arrives as false rather than as a throw, which is why the future's failure handler never saw it.
            future.whenComplete((success, failure) -> {
                if (failure != null || !Boolean.TRUE.equals(success)) {
                    this.sendOnPrimaryThread(() -> user.sendTl("teleportRefused"));
                    return;
                }
                this.sendOnPrimaryThread(() -> {
                    player.sendTl("requestAcceptedAuto", user.getDisplayName());
                    user.sendTl("requestAcceptedFromAuto", player.getDisplayName());
                });
            });
            throw new NoChargeException();
        }

        final TPARequestEvent tpaEvent = new TPARequestEvent(user.getSource(), player, false);
        ess.getServer().getPluginManager().callEvent(tpaEvent);
        if (tpaEvent.isCancelled()) {
            throw new TranslatableException("teleportRequestCancelled", player.getDisplayName());
        }
        player.requestTeleport(user, false);
        player.sendTl("teleportRequest", user.getDisplayName());
        player.sendTl("typeTpaccept");
        player.sendTl("typeTpdeny");
        if (ess.getSettings().getTpaAcceptCancellation() != 0) {
            player.sendTl("teleportRequestTimeoutInfo", ess.getSettings().getTpaAcceptCancellation());
        }

        user.sendTl("requestSent", player.getDisplayName());
        if (user.isAuthorized("essence.tpacancel")) {
            user.sendTl("typeTpacancel");
        }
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
