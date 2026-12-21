package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtpohere extends EssenceCommand {
    public Commandtpohere() {
        super("tpohere");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        //Just basically the old tphere command
        final User player = getPlayer(server, user, args, 0);

        if (user.getWorld() != player.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !player.isAuthorized("essence.worlds." + user.getWorld().getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + user.getWorld().getName());
        }

        // The future belongs to the player who travels: bound to the sender instead, a refusal reached the one who
        // asked for the bring and not the one who stayed where they were. The sender is told as well, because
        // otherwise the operator keeps believing the player had been brought.
        final CompletableFuture<Boolean> future = getNewTeleportFuture(player, user.getSource(), commandLabel);
        player.getAsyncTeleport().now(user.getBase(), false, TeleportCause.COMMAND, future);
        future.thenAccept(success -> {
            if (!success) {
                this.sendOnPrimaryThread(() -> user.sendTl("teleportRefused"));
            }
        });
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
