package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandgetpos extends EssenceCommand {
    public Commandgetpos() {
        super("getpos");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length > 0) {
            if (args.length != 1) {
                // A word past the target name used to be dropped in silence while the target's position was printed,
                // so the sender believed the whole line they typed had been read.
                throw new NotEnoughArgumentsException();
            }
            if (!user.isAuthorized("essence.getpos.others")) {
                // Falling through printed the sender's own coordinates under the name that was typed: a well-formed
                // answer about somebody else is worse than a refusal, because the moderator believes it.
                throw new TranslatableException("noPerm", "essence.getpos.others");
            }
            final User otherUser = getPlayer(server, user, args, 0);
            outputPosition(user.getSource(), otherUser.getLocation(), user.getLocation());
            return;
        }
        outputPosition(user.getSource(), user.getLocation(), null);
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 1) {
            throw new NotEnoughArgumentsException();
        }
        final User user = getPlayer(server, args, 0, true, false);
        outputPosition(sender, user.getLocation(), null);
    }

    private void outputPosition(final CommandSource sender, final Location coords, final Location distance) {
        sender.sendTl("currentWorld", coords.getWorld().getName());
        sender.sendTl("posX", coords.getBlockX());
        sender.sendTl("posY", coords.getBlockY());
        sender.sendTl("posZ", coords.getBlockZ());
        sender.sendTl("posYaw", (coords.getYaw() + 360) % 360);
        sender.sendTl("posPitch", coords.getPitch());
        if (distance != null && coords.getWorld().equals(distance.getWorld())) {
            sender.sendTl("distance", coords.distance(distance));
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.getpos.others")) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
