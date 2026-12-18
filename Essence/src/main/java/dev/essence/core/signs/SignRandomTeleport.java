package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.RandomTeleport;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.Location;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.concurrent.CompletableFuture;

public class SignRandomTeleport extends EssenceSign {
    public SignRandomTeleport() {
        super("RandomTeleport");
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException, MaxMoneyException {
        final String name = sign.getLine(1);
        final RandomTeleport randomTeleport = ess.getRandomTeleport();
        final CompletableFuture<Location> lookup = randomTeleport.getRandomLocation(name);
        lookup.thenAccept(location -> {
            final CompletableFuture<Boolean> future = new CompletableFuture<>();
            future.thenAccept(success -> {
                if (success) {
                    player.sendTl("tprSuccess");
                } else {
                    player.sendTl("tprSignFailed");
                }
            });
            future.exceptionally(failure -> {
                // The async teleport hands a failure to this future and to nothing else, so the sign reports it here.
                showError(ess, player.getSource(), failure, this.signName);
                return false;
            });
            player.getAsyncTeleport().now(location, false, PlayerTeleportEvent.TeleportCause.COMMAND, future);
        });
        lookup.exceptionally(failure -> {
            // The lookup is asynchronous, so the handler above has already returned: a failure has to be reported here.
            showError(ess, player.getSource(), failure, this.signName);
            return null;
        });
        return true;
    }
}
