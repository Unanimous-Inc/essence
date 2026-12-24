package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.utils.FloatUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtppos extends EssenceCommand {
    public Commandtppos() {
        super("tppos");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }

        final double x = coordinate(args[0], user.getLocation().getX());
        final double y = coordinate(args[1], user.getLocation().getY());
        final double z = coordinate(args[2], user.getLocation().getZ());
        final Location loc = new Location(user.getWorld(), x, y, z, user.getLocation().getYaw(), user.getLocation().getPitch());
        if (args.length == 4) {
            loc.setWorld(this.getWorld(user, args[3]));
        }
        if (args.length > 4) {
            loc.setYaw((angle(args[3]) + 360) % 360);
            loc.setPitch(angle(args[4]));
        }
        if (args.length > 5) {
            loc.setWorld(this.getWorld(user, args[5]));
        }
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)
                || x > 30000000 || y > 30000000 || z > 30000000 || x < -30000000 || y < -30000000 || z < -30000000) {
            throw new NotEnoughArgumentsException(user.playerTl("teleportInvalidLocation"));
        }
        final Trade charge = new Trade(this.getName(), ess);
        charge.isAffordableFor(user);
        final CompletableFuture<Boolean> future = getNewTeleportFuture(user, user.getSource(), commandLabel);
        user.getAsyncTeleport().teleport(loc, charge, TeleportCause.COMMAND, future);
        future.thenAccept(success -> {
            if (success) {
                this.sendOnPrimaryThread(() -> user.sendTl("teleporting", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ()));
            }
        });

        throw new NoChargeException();
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 4) {
            throw new NotEnoughArgumentsException();
        }

        final User user = getPlayer(server, args, 0, true, false);
        final double x = coordinate(args[1], user.getLocation().getX());
        final double y = coordinate(args[2], user.getLocation().getY());
        final double z = coordinate(args[3], user.getLocation().getZ());
        final Location loc = new Location(user.getWorld(), x, y, z, user.getLocation().getYaw(), user.getLocation().getPitch());
        // The node is the mover's: the console /tppos <player> ... <world> form resolved the world without asking it.
        if (args.length == 5) {
            loc.setWorld(this.getWorld(user, args[4]));
        }
        if (args.length > 5) {
            loc.setYaw((angle(args[4]) + 360) % 360);
            loc.setPitch(angle(args[5]));
        }
        if (args.length > 6) {
            loc.setWorld(this.getWorld(user, args[6]));
        }
        if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)
                || x > 30000000 || y > 30000000 || z > 30000000 || x < -30000000 || y < -30000000 || z < -30000000) {
            throw new NotEnoughArgumentsException(sender.tl("teleportInvalidLocation"));
        }
        final CompletableFuture<Boolean> future = getNewTeleportFuture(user, user.getSource(), commandLabel);
        user.getAsyncTeleport().teleport(loc, null, TeleportCause.COMMAND, future);
        future.thenAccept(success -> {
            if (success) {
                this.sendOnPrimaryThread(() -> {
                    sender.sendTl("teleporting", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                    user.sendTl("teleporting", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                });
            }
        });
    }

    /**
     * A coordinate as typed, including a leading {@code ~}. A value that is not a number is the command's own argument
     * refusal: letting {@code Double.parseDouble}'s exception escape made the dispatcher log a WARNING and file a Sentry
     * event for every mistyped {@code /tppos}.
     *
     * @param arg the coordinate as typed
     * @param origin the sender's coordinate a {@code ~} is relative to
     * @return the absolute coordinate
     * @throws NotEnoughArgumentsException when the argument is not a number
     */
    private static double coordinate(final String arg, final double origin) throws NotEnoughArgumentsException {
        try {
            if (arg.startsWith("~")) {
                return arg.length() > 1 ? origin + Double.parseDouble(arg.substring(1)) : origin;
            }
            return Double.parseDouble(arg);
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }
    }

    /**
     * A yaw or pitch as typed. A value that is not a number is the command's own argument refusal, for the same reason
     * as {@link #coordinate(String, double)}.
     *
     * @param arg the angle as typed
     * @return the angle
     * @throws NotEnoughArgumentsException when the argument is not a number
     */
    private static float angle(final String arg) throws NotEnoughArgumentsException {
        try {
            return FloatUtil.parseFloat(arg);
        } catch (final NumberFormatException ex) {
            throw new NotEnoughArgumentsException(ex);
        }
    }

    /**
     * Resolves a world argument for a player sender. A name that is not a loaded world, and a numeric argument past
     * the loaded world count, both resolve to null; the player is told so instead of failing on the name of a world
     * that does not exist.
     */
    private World getWorld(final User user, final String name) throws TranslatableException {
        final World world = this.getWorld(name);
        if (user.getWorld() != world && this.ess.getSettings().isWorldTeleportPermissions()
                && !user.isAuthorized("essence.worlds." + world.getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + world.getName());
        }
        return world;
    }

    private World getWorld(final String name) throws TranslatableException {
        final World world = this.ess.getWorld(name);
        if (world == null) {
            throw new TranslatableException("invalidWorld");
        }
        return world;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1 || args.length == 2 || args.length == 3) {
            return Lists.newArrayList("~0");
        } else if (args.length == 4 || args.length == 5) {
            return Lists.newArrayList("0");
        } else if (args.length == 6) {
            final List<String> worlds = Lists.newArrayList();
            for (final World world : server.getWorlds()) {
                worlds.add(world.getName());
            }
            return worlds;
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2 || args.length == 3 || args.length == 4) {
            return Lists.newArrayList("~0");
        } else if (args.length == 5 || args.length == 6) {
            return Lists.newArrayList("0");
        } else if (args.length == 7) {
            final List<String> worlds = Lists.newArrayList();
            for (final World world : server.getWorlds()) {
                worlds.add(world.getName());
            }
            return worlds;
        } else {
            return Collections.emptyList();
        }
    }
}
