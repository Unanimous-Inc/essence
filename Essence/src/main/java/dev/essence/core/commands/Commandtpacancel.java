package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

public class Commandtpacancel extends EssenceCommand {

    public Commandtpacancel() {
        super("tpacancel");
    }

    /**
     * Cancel {@link User}'s tp request if its {@code requester} is equal to the given {@code requester}.
     *
     * @param user      user holding tp request
     * @param requester tp requester
     * @return whether tp was cancelled
     */
    public static boolean cancelTeleportRequest(final User user, final User requester) {
        return user.removeTpaRequest(requester.getName()) != null;
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            int cancellations = 0;
            for (final User onlineUser : ess.getOnlineUsers()) {
                if (onlineUser == user) continue;
                if (cancelTeleportRequest(onlineUser, user)) {
                    cancellations++;
                }
            }
            if (cancellations > 0) {
                user.sendTl("teleportRequestAllCancelled", cancellations);
            } else {
                throw new TranslatableException("noPendingRequest");
            }
        } else {
            final User targetPlayer = getPlayer(server, user, args, 0);
            if (!cancelTeleportRequest(targetPlayer, user)) {
                // The named form used to say nothing when there was nothing to cancel, which reads as a request that
                // was cancelled; the no-argument form refuses for the same situation.
                throw new TranslatableException("noPendingRequestWith", targetPlayer.getName());
            }
            user.sendTl("teleportRequestSpecificCancelled", targetPlayer.getName());
        }
    }
}
