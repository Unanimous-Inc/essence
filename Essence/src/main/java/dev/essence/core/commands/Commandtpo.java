package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtpo extends EssenceCommand {
    public Commandtpo() {
        super("tpo");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        switch (args.length) {
            case 0:
                throw new NotEnoughArgumentsException();

            case 1:
                final User player = getPlayer(server, user, args, 0);
                if (user.getWorld() != player.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + player.getWorld().getName())) {
                    throw new TranslatableException("noPerm", "essence.worlds." + player.getWorld().getName());
                }
                user.getAsyncTeleport().now(player.getBase(), false, TeleportCause.COMMAND, getNewTeleportFuture(user, user.getSource(), commandLabel));
                break;

            default:
                if (!user.isAuthorized("essence.tp.others")) {
                    throw new TranslatableException("noPerm", "essence.tp.others");
                }
                final User target = getPlayer(server, user, args, 0);
                final User toPlayer = getPlayer(server, user, args, 1);

                // The node belongs to the player who travels: /tpo <player> <toPlayer> moves `target`, so an operator's
                // own grant for the destination world must not stand in for the mover's, nor refuse in its place.
                if (target.getWorld() != toPlayer.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !target.isAuthorized("essence.worlds." + toPlayer.getWorld().getName())) {
                    throw new TranslatableException("noPerm", "essence.worlds." + toPlayer.getWorld().getName());
                }

                final CompletableFuture<Boolean> future = getNewTeleportFuture(target, user.getSource(), commandLabel);
                target.getAsyncTeleport().now(toPlayer.getBase(), false, TeleportCause.COMMAND, future);
                future.thenAccept(success -> {
                    if (success) {
                        target.sendTl("teleportAtoB", user.getDisplayName(), toPlayer.getDisplayName());
                    } else {
                        // The moved player reads teleportRefused from the future; the operator who typed /tpo has no
                        // other signal that the player stayed where they were.
                        this.sendOnPrimaryThread(() -> user.sendTl("teleportRefused"));
                    }
                });
                break;
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        // Don't handle coords
        if (args.length == 1 || (args.length == 2 && user.isAuthorized("essence.tp.others"))) {
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }
}
