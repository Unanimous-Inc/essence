package dev.essence.core.commands;

import dev.essence.core.AsyncTeleport;
import dev.essence.core.IUser;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.events.TeleportRequestResponseEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtpaccept extends EssenceCommand {
    public Commandtpaccept() {
        super("tpaccept");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final boolean acceptAll;
        if (args.length > 0) {
            acceptAll = args[0].equals("*") || args[0].equalsIgnoreCase("all");
        } else {
            acceptAll = false;
        }

        if (!user.hasPendingTpaRequests(true, acceptAll)) {
            throw new TranslatableException("noPendingRequest");
        }

        if (args.length > 0) {
            if (acceptAll) {
                acceptAllRequests(user, commandLabel);
                throw new NoChargeException();
            }
            this.handleTeleport(user, user.getOutstandingTpaRequest(getPlayer(server, user, args, 0).getName(), true), commandLabel, true);
        } else {
            this.handleTeleport(user, user.getNextTpaRequest(true, false, false), commandLabel, true);
        }
        throw new NoChargeException();
    }

    private void acceptAllRequests(final User user, final String commandLabel) throws Exception {
        int count = 0;
        for (final String name : new ArrayList<>(user.getPendingTpaKeys())) {
            final IUser.TpaRequest request = user.getOutstandingTpaRequest(name, false);
            if (request == null || request.isHere()) {
                continue;
            }
            try {
                if (!this.handleTeleport(user, request, commandLabel, false)) {
                    // A cancelled answer leaves its request pending, as it does on a single /tpaccept, and the sweep
                    // still walks the requests behind it instead of asking this one again.
                    continue;
                }
                count++;
            } catch (Exception e) {
                ess.showError(user.getSource(), e, commandLabel);
            }
            user.removeTpaRequest(request.getName());
        }
        user.sendTl("requestAcceptedAll", count);
    }

    @Override
    protected List<String> getTabCompleteOptions(Server server, User user, String commandLabel, String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>(user.getPendingTpaKeys());
            options.add("*");
            return options;
        } else {
            return Collections.emptyList();
        }
    }

    private boolean handleTeleport(final User user, final IUser.TpaRequest request, String commandLabel, final boolean announce) throws Exception {
        if (request == null) {
            throw new TranslatableException("noPendingRequest");
        }
        final User requester = ess.getUser(request.getRequesterUuid());

        if (!requester.getBase().isOnline()) {
            user.removeTpaRequest(request.getName());
            throw new TranslatableException("noPendingRequest");
        }

        if (request.isHere() && !requester.isAuthorized("essence.tpahere") && !requester.isAuthorized("essence.tpaall")) {
            throw new TranslatableException("noPendingRequest");
        }

        // The pending request is real; telling the accepter there is none hid which world node refused them.
        if (request.isHere() && user.getWorld() != requester.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + requester.getWorld().getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + requester.getWorld().getName());
        }

        // A plain /tpa request is accepted by the player who was asked, and it is the requester who travels into the
        // accepter's world: asking the accepter for the requester's world refused an accept the accepter was not making
        // and never asked the player who moves whether they may enter.
        if (!request.isHere() && (!requester.isAuthorized("essence.tpa") || (user.getWorld() != requester.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !requester.isAuthorized("essence.worlds." + user.getWorld().getName())))) {
            throw new TranslatableException("noPendingRequest");
        }

        final TeleportRequestResponseEvent event = new TeleportRequestResponseEvent(user, requester, request, true);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            if (ess.getSettings().isDebug()) {
                ess.getLogger().info("TPA accept cancelled by API for " + user.getName() + " (requested by " + requester.getName() + ")");
            }
            user.sendTl("cancelledByAPlugin");
            // Nothing was accepted, so the caller must not announce one or count this target as one.
            return false;
        }

        if (announce) {
            // After the event, never before it: the accept was announced ahead of this check, so a refused accept told
            // the player it had happened while the request was still pending.
            user.sendTl("requestAccepted");
        }
        final Trade charge = new Trade(this.getName(), ess);
        requester.sendTl("requestAcceptedFrom", user.getDisplayName());

        // The accept is announced before this point, so the future has to answer for the move as well as for a throw:
        // a refusal arrives as false and never reaches an exception handler, and the request is spent only once the
        // teleport it was spent on actually happened.
        final User teleportee = request.isHere() ? user : requester;
        final CompletableFuture<Boolean> future = getNewExceptionFuture(requester.getSource(), commandLabel);
        future.whenComplete((success, failure) -> {
            if (failure != null) {
                this.sendOnPrimaryThread(() -> user.sendTl("pendingTeleportCancelled"));
                return;
            }
            if (!Boolean.TRUE.equals(success)) {
                this.sendOnPrimaryThread(() -> teleportee.sendTl("teleportRefused"));
                return;
            }
            this.sendOnPrimaryThread(() -> user.removeTpaRequest(request.getName()));
        });
        if (request.isHere()) {
            final Location loc = request.getLocation();
            final AsyncTeleport teleport = requester.getAsyncTeleport();
            teleport.setTpType(AsyncTeleport.TeleportType.TPA);
            future.thenAccept(success -> {
                if (success) {
                    // This branch moves the acceptor to the requester, so the acceptor is who "Teleporting..." is
                    // about: the requester was told they were moving while they stood still.
                    user.sendTl("teleporting", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                }
            });
            teleport.teleportPlayer(user, loc, charge, TeleportCause.COMMAND, future);
        } else {
            final AsyncTeleport teleport = requester.getAsyncTeleport();
            teleport.setTpType(AsyncTeleport.TeleportType.TPA);
            teleport.teleport(user.getBase(), charge, TeleportCause.COMMAND, future);
        }
        return true;
    }
}
