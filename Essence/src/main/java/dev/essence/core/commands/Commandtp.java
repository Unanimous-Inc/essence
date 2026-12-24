package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtp extends EssenceCommand {
    public Commandtp() {
        super("tp");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final CompletableFuture<Boolean> future = getNewTeleportFuture(user, user.getSource(), commandLabel);
        switch (args.length) {
            case 0:
                throw new NotEnoughArgumentsException();
            case 1:
                final User player = getPlayer(server, user, args, 0, false, true);

                if (!player.isTeleportEnabled()) {
                    throw new TranslatableException("teleportDisabled", player.getDisplayName());
                }

                if (!player.getBase().isOnline()) {
                    if (user.isAuthorized("essence.tpoffline")) {
                        throw new TranslatableException("teleportOffline", player.getDisplayName());
                    }
                    throw new PlayerNotFoundException();
                }

                if (user.getWorld() != player.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + player.getWorld().getName())) {
                    throw new TranslatableException("noPerm", "essence.worlds." + player.getWorld().getName());
                }
                final Trade charge = new Trade(this.getName(), ess);
                charge.isAffordableFor(user);
                user.getAsyncTeleport().teleport(player.getBase(), charge, TeleportCause.COMMAND, future);
                MetricsAccess.increment(ess, MetricsCatalog.TELEPORT_PREFIX + "tp");
                throw new NoChargeException();
            case 3:
                if (!user.isAuthorized("essence.tp.position")) {
                    throw new TranslatableException("noPerm", "essence.tp.position");
                }
                final double x2;
                final double y2;
                final double z2;
                try {
                    x2 = coordinate(args[0], user.getLocation().getX());
                    y2 = coordinate(args[1], user.getLocation().getY());
                    z2 = coordinate(args[2], user.getLocation().getZ());
                } catch (final NumberFormatException ex) {
                    throw new NotEnoughArgumentsException(ex);
                }
                if (x2 > 30000000 || y2 > 30000000 || z2 > 30000000 || x2 < -30000000 || y2 < -30000000 || z2 < -30000000) {
                    throw new NotEnoughArgumentsException(user.playerTl("teleportInvalidLocation"));
                }
                final Location locpos = new Location(user.getWorld(), x2, y2, z2, user.getLocation().getYaw(), user.getLocation().getPitch());
                user.getAsyncTeleport().now(locpos, true, TeleportCause.COMMAND, future);
                future.thenAccept(success -> {
                    if (success) {
                        this.sendOnPrimaryThread(() -> user.sendTl("teleporting", locpos.getWorld().getName(), locpos.getBlockX(), locpos.getBlockY(), locpos.getBlockZ()));
                    }
                });
                break;
            case 4:
                if (!user.isAuthorized("essence.tp.others")) {
                    throw new TranslatableException("noPerm", "essence.tp.others");
                }
                if (!user.isAuthorized("essence.tp.position")) {
                    throw new TranslatableException("noPerm", "essence.tp.position");
                }
                final User target2 = getPlayer(server, user, args, 0);
                final double x;
                final double y;
                final double z;
                try {
                    x = coordinate(args[1], target2.getLocation().getX());
                    y = coordinate(args[2], target2.getLocation().getY());
                    z = coordinate(args[3], target2.getLocation().getZ());
                } catch (final NumberFormatException ex) {
                    throw new NotEnoughArgumentsException(ex);
                }
                if (x > 30000000 || y > 30000000 || z > 30000000 || x < -30000000 || y < -30000000 || z < -30000000) {
                    throw new NotEnoughArgumentsException(user.playerTl("teleportInvalidLocation"));
                }
                final Location locposother = new Location(target2.getWorld(), x, y, z, target2.getLocation().getYaw(), target2.getLocation().getPitch());
                if (!target2.isTeleportEnabled()) {
                    throw new TranslatableException("teleportDisabled", target2.getDisplayName());
                }
                target2.getAsyncTeleport().now(locposother, false, TeleportCause.COMMAND, future);
                future.thenAccept(success -> {
                    if (success) {
                        this.sendOnPrimaryThread(() -> {
                            user.sendTl("teleporting", locposother.getWorld().getName(), locposother.getBlockX(), locposother.getBlockY(), locposother.getBlockZ());
                            target2.sendTl("teleporting", locposother.getWorld().getName(), locposother.getBlockX(), locposother.getBlockY(), locposother.getBlockZ());
                        });
                    }
                });
                break;
            case 2:
            default:
                if (!user.isAuthorized("essence.tp.others")) {
                    throw new TranslatableException("noPerm", "essence.tp.others");
                }
                final User target = getPlayer(server, user, args, 0);
                final User toPlayer = getPlayer(server, user, args, 1);
                if (!target.isTeleportEnabled()) {
                    throw new TranslatableException("teleportDisabled", target.getDisplayName());
                }
                if (!toPlayer.isTeleportEnabled()) {
                    throw new TranslatableException("teleportDisabled", toPlayer.getDisplayName());
                }
                if (target.getWorld() != toPlayer.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !target.isAuthorized("essence.worlds." + toPlayer.getWorld().getName())) {
                    throw new TranslatableException("noPerm", "essence.worlds." + toPlayer.getWorld().getName());
                }
                target.getAsyncTeleport().now(toPlayer.getBase(), false, TeleportCause.COMMAND, future);
                // Said once the move happened, the way the position branches in this command say it: a past-tense
                // "teleported you to" is a claim about the player's position, and a move another plugin refused must
                // not leave them believing it. A refusal reaches the moved player here, because the future on this
                // branch belongs to the sender.
                future.thenAccept(success -> this.sendOnPrimaryThread(() -> {
                    if (success) {
                        target.sendTl("teleportAtoB", user.getDisplayName(), toPlayer.getDisplayName());
                    } else if (user != target) {
                        target.sendTl("teleportRefused");
                    }
                }));
                break;
        }
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        final User target = getPlayer(server, args, 0, true, false);
        if (args.length == 2) {
            final User toPlayer = getPlayer(server, args, 1, true, false);
            final CompletableFuture<Boolean> moved = getNewTeleportFuture(target, sender, commandLabel);
            target.getAsyncTeleport().now(toPlayer.getBase(), false, TeleportCause.COMMAND, moved);
            moved.thenAccept(success -> this.sendOnPrimaryThread(() -> {
                if (success) {
                    target.sendTl("teleportAtoB", Console.displayName(), toPlayer.getDisplayName());
                } else {
                    sender.sendTl("teleportRefused");
                }
            }));
        } else if (args.length > 3) {
            final double x;
            final double y;
            final double z;
            try {
                x = coordinate(args[1], target.getLocation().getX());
                y = coordinate(args[2], target.getLocation().getY());
                z = coordinate(args[3], target.getLocation().getZ());
            } catch (final NumberFormatException ex) {
                throw new NotEnoughArgumentsException(ex);
            }
            if (x > 30000000 || y > 30000000 || z > 30000000 || x < -30000000 || y < -30000000 || z < -30000000) {
                throw new NotEnoughArgumentsException(sender.tl("teleportInvalidLocation"));
            }
            final Location loc = new Location(target.getWorld(), x, y, z, target.getLocation().getYaw(), target.getLocation().getPitch());
            final CompletableFuture<Boolean> future = getNewTeleportFuture(target, sender, commandLabel);
            target.getAsyncTeleport().now(loc, false, TeleportCause.COMMAND, future);
            future.thenAccept(success -> {
                if (success) {
                    this.sendOnPrimaryThread(() -> {
                        sender.sendTl("teleporting", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                        target.sendTl("teleporting", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                    });
                } else {
                    // The moved player reads teleportRefused from the future; the operator who typed the command is
                    // told teleporting only on success, so a refusal left them with silence.
                    this.sendOnPrimaryThread(() -> sender.sendTl("teleportRefused"));
                }
            });
        } else {
            throw new NotEnoughArgumentsException();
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

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        // Don't handle coords
        if (args.length == 1 || args.length == 2) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }

    /**
     * A coordinate as the sender typed it: absolute, or relative to {@code origin} when it starts with a
     * tilde. The parse is left to {@link Double#parseDouble} so its exception reaches the caller, which is
     * where the usage line belongs.
     */
    private static double coordinate(final String arg, final double origin) {
        if (!arg.startsWith("~")) {
            return Double.parseDouble(arg);
        }
        return arg.length() > 1 ? origin + Double.parseDouble(arg.substring(1)) : origin;
    }
}
