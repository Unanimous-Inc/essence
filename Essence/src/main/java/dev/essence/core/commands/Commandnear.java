package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.legacy.api.TranslatableException;
import com.google.common.collect.Lists;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Queue;

public class Commandnear extends EssenceCommand {
    public Commandnear() {
        super("near");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        long maxRadius = ess.getSettings().getNearRadius();

        if (maxRadius == 0) {
            maxRadius = 200;
        }

        long radius = maxRadius;

        User otherUser = null;

        if (args.length > 0) {
            try {
                radius = Long.parseLong(args[0]);
            } catch (final NumberFormatException e) {
                // An argument that is not a radius is a name: swallowing the lookup left otherUser null and answered
                // the sender with their own neighbours, so the name they typed was ignored without a word.
                otherUser = getPlayer(server, user, args, 0);
            }
            if (args.length > 1) {
                // A radius that is not a number used to be swallowed, so the listing came back at the server
                // default radius with no word about the radius the sender typed.
                radius = parseRadius(args[1]);
            }
        }

        radius = Math.abs(radius);

        if (radius > maxRadius && !user.isAuthorized("essence.near.maxexempt")) {
            user.sendTl("radiusTooBig", maxRadius);
            radius = maxRadius;
        }

        if (otherUser != null && !user.isAuthorized("essence.near.others")) {
            // Naming a player used to be swallowed and answered with the sender's own neighbours, so
            // the sender could not tell that the name they gave was ignored.
            throw new TranslatableException("noPerm", "essence.near.others");
        }
        if (otherUser == null) {
            otherUser = user;
        }
        user.sendTl("nearbyPlayers", AdventureUtil.parsed(getLocal(user.getSource(), otherUser, radius)));
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }
        final User otherUser = getPlayer(server, args, 0, true, false);
        long radius = 200;
        if (args.length > 1) {
            radius = parseRadius(args[1]);
        }
        sender.sendTl("nearbyPlayers", AdventureUtil.parsed(getLocal(sender, otherUser, radius)));
    }

    private static long parseRadius(final String raw) throws NotEnoughArgumentsException {
        try {
            return Long.parseLong(raw);
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }
    }

    private String getLocal(final CommandSource source, final User user, final long radius) {
        final Location loc = user.getLocation();
        final World world = loc.getWorld();
        final StringBuilder output = new StringBuilder();
        // Squaring in a long wraps above this to a negative, and a negative square answers "nobody
        // nearby" for a radius that is meant to mean everyone. This is the widest radius that fits.
        final long radiusSquared = radius > 3_037_000_499L ? Long.MAX_VALUE : radius * radius;
        final boolean showHidden = user.canInteractVanished();

        final Queue<User> nearbyPlayers = new PriorityQueue<>((o1, o2) -> (int) (o1.getLocation().distanceSquared(loc) - o2.getLocation().distanceSquared(loc)));

        for (final User player : ess.getOnlineUsers()) {
            if (!player.equals(user) && !player.isAuthorized("essence.near.exclude") && (!player.isHidden(user.getBase()) || showHidden || !player.isHiddenFrom(user.getBase()))) {
                final Location playerLoc = player.getLocation();
                if (playerLoc.getWorld() != world) {
                    continue;
                }

                final long delta = (long) playerLoc.distanceSquared(loc);
                if (delta < radiusSquared) {
                    nearbyPlayers.offer(player);
                }
            }
        }

        while (!nearbyPlayers.isEmpty()) {
            if (output.length() > 0) {
                output.append(", ");
            }
            final User nearbyPlayer = nearbyPlayers.poll();
            if (nearbyPlayer == null) {
                continue;
            }
            output.append(user.playerTl("nearbyPlayersList", nearbyPlayer.getDisplayName(), (long)nearbyPlayer.getLocation().distance(loc)));
        }

        return output.length() > 1 ? output.toString() : source.tl("none");
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (user.isAuthorized("essence.near.others")) {
            if (args.length == 1) {
                return getPlayers(user);
            } else if (args.length == 2) {
                return Lists.newArrayList(Integer.toString(ess.getSettings().getNearRadius()));
            } else {
                return Collections.emptyList();
            }
        } else {
            if (args.length == 1) {
                return Lists.newArrayList(Integer.toString(ess.getSettings().getNearRadius()));
            } else {
                return Collections.emptyList();
            }
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2) {
            return Lists.newArrayList(Integer.toString(ess.getSettings().getNearRadius()));
        } else {
            return Collections.emptyList();
        }
    }
}
