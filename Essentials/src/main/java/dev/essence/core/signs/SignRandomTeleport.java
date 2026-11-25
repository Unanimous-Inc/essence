package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.RandomTeleport;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssentials;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.concurrent.CompletableFuture;

public class SignRandomTeleport extends EssentialsSign {
    public SignRandomTeleport() {
        super("RandomTeleport");
    }

    @Override
    protected boolean onSignInteract(ISign sign, User player, String username, IEssentials ess) throws SignException, ChargeException, MaxMoneyException {
        final String name = sign.getLine(1);
        final RandomTeleport randomTeleport = ess.getRandomTeleport();
        randomTeleport.getRandomLocation(name).thenAccept(location -> {
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            future.thenAccept(success -> {
                if (success) {
                    player.sendTl("tprSuccess");
                }
            });
            player.getAsyncTeleport().now(location, false, PlayerTeleportEvent.TeleportCause.COMMAND, future);
        });
        return true;
    }
}
