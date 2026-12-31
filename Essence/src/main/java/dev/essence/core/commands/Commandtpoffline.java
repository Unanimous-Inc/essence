package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.concurrent.CompletableFuture;

public class Commandtpoffline extends EssenceCommand {

    public Commandtpoffline() {
        super("tpoffline");
    }

    @Override
    public void run(final Server server, final User user, final String label, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        } else {
            final User target = getPlayer(server, args, 0, true, true);
            final Location logout = target.getLogoutLocation();

            if (logout == null) {
                user.sendTl("teleportOfflineUnknown", target.getDisplayName());
                throw new NoChargeException();
            }

            if (user.getWorld() != logout.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + logout.getWorld().getName())) {
                throw new TranslatableException("noPerm", "essence.worlds." + logout.getWorld().getName());
            }

            final CompletableFuture<Boolean> future = getNewTeleportFuture(user, user.getSource(), label);
            future.thenAccept(success -> {
                if (success) {
                    user.sendTl("teleporting", logout.getWorld().getName(), logout.getBlockX(), logout.getBlockY(), logout.getBlockZ());
                }
            });
            user.getAsyncTeleport().now(logout, false, PlayerTeleportEvent.TeleportCause.COMMAND, future);
        }
    }
}

