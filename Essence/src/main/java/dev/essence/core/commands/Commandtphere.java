package dev.essence.core.commands;

import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtphere extends EssenceCommand {
    public Commandtphere() {
        super("tphere");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final User player = getPlayer(server, user, args, 0);
        if (!player.isTeleportEnabled()) {
            throw new TranslatableException("teleportDisabled", player.getDisplayName());
        }
        if (user.getWorld() != player.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + user.getWorld().getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + user.getWorld().getName());
        }
        final CompletableFuture<Boolean> future = getNewTeleportFuture(player, user.getSource(), commandLabel);
        user.getAsyncTeleport().teleportPlayer(player, user.getBase(), new Trade(this.getName(), ess), TeleportCause.COMMAND, future);
        future.thenAccept(success -> {
            if (!success) {
                // The refusal reaches the player being moved, because the future is bound to them, but nothing
                // reached the operator who asked for it: /tphere left them believing the player had been brought.
                this.sendOnPrimaryThread(() -> user.sendTl("teleportRefused"));
            }
        });
        throw new NoChargeException();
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
