package dev.essence.core.commands;

import dev.essence.core.OfflinePlayerStub;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.core.utils.StringUtil;
import io.papermc.lib.PaperLib;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserTeleportHomeEvent;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

public class Commandhome extends EssenceCommand {
    public Commandhome() {
        super("home");
    }

    // This method contains an undocumented translation parameters #EasterEgg
    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final Trade charge = new Trade(this.getName(), ess);
        User player = user;
        String homeName = "";
        final String[] nameParts;
        if (args.length > 0) {
            nameParts = args[0].split(":");
            if (nameParts[0].length() == args[0].length() || !user.isAuthorized("essence.home.others")) {
                homeName = nameParts[0];
            } else {
                player = getPlayer(server, nameParts, 0, true, true);
                if (nameParts.length > 1) {
                    homeName = nameParts[1];
                }
            }
        }
        try {
            if ("bed".equalsIgnoreCase(homeName)) {
                if (!user.isAuthorized("essence.home.bed")) {
                    throw new TranslatableException("noPerm", "essence.home.bed");
                }
                if (!player.getBase().isOnline() || player.getBase() instanceof OfflinePlayerStub) {
                    throw new TranslatableException("bedOffline");
                }
                PaperLib.getBedSpawnLocationAsync(player.getBase(), true).whenComplete((location, failure) -> {
                    if (failure != null) {
                        // A lookup that failed exceptionally never reached the thenAccept, so the player was told
                        // nothing at all about the bed they asked for.
                        showError(user.getBase(), new TranslatableException(failure, "errorWithMessage", failure.getMessage()), commandLabel);
                        return;
                    }
                    final CompletableFuture<Boolean> future = getNewTeleportFuture(user, user.getSource(), commandLabel);
                    if (location != null) {
                        // The bed path moved a player across worlds without asking the mover for the destination's
                        // node, where the named-home path in goHome refuses the same move.
                        if (user.getWorld() != location.getWorld() && ess.getSettings().isWorldHomePermissions()
                                && !user.isAuthorized("essence.worlds." + location.getWorld().getName())) {
                            showError(user.getBase(), new TranslatableException("noPerm", "essence.worlds." + location.getWorld().getName()), commandLabel);
                            return;
                        }
                        final UserTeleportHomeEvent event = new UserTeleportHomeEvent(user, "bed", location, UserTeleportHomeEvent.HomeType.BED);
                        server.getPluginManager().callEvent(event);
                        if (event.isCancelled()) {
                            user.sendTl("cancelledByAPlugin");
                            return;
                        }
                        future.thenAccept(success -> {
                            if (success) {
                                user.sendTl("teleportHome", "bed");
                            }
                        });
                        user.getAsyncTeleport().teleport(location, charge, TeleportCause.COMMAND, future);
                    } else {
                        showError(user.getBase(), new TranslatableException("bedMissing"), commandLabel);
                    }
                });
                throw new NoChargeException();
            }
            goHome(user, player, homeName.toLowerCase(Locale.ENGLISH), charge, getNewTeleportFuture(user, user.getSource(), commandLabel));
        } catch (final NotEnoughArgumentsException e) {
            final User finalPlayer = player;
            final CompletableFuture<Location> message = new CompletableFuture<>();
            message.thenAccept(bed -> {
                final List<String> homes = finalPlayer.getHomes();
                if (homes.isEmpty() && finalPlayer.equals(user)) {
                    if (ess.getSettings().isSpawnIfNoHome()) {
                        final boolean useBed = bed != null && user.isAuthorized("essence.home.bed");
                        final UserTeleportHomeEvent event = new UserTeleportHomeEvent(user, null, useBed ? bed : finalPlayer.getWorld().getSpawnLocation(), useBed ? UserTeleportHomeEvent.HomeType.BED : UserTeleportHomeEvent.HomeType.SPAWN);
                        server.getPluginManager().callEvent(event);
                        if (!event.isCancelled()) {
                            if (useBed) {
                                user.getAsyncTeleport().respawn(charge, TeleportCause.COMMAND, getNewTeleportFuture(user, user.getSource(), commandLabel));
                            } else {
                                user.getAsyncTeleport().teleport(finalPlayer.getWorld().getSpawnLocation(), charge, TeleportCause.COMMAND, getNewTeleportFuture(user, user.getSource(), commandLabel));
                            }
                        }
                    } else {
                        showError(user.getBase(), new TranslatableException("noHomeSetPlayer"), commandLabel);
                    }
                } else if (homes.isEmpty()) {
                    showError(user.getBase(), new TranslatableException("noHomeSetPlayer"), commandLabel);
                } else if (!finalPlayer.hasValidHomes()) {
                    // Every home the player has is set up for a world this server does not have loaded, so each one
                    // resolves to nothing. "You have no home set" sends them to /sethome for a home they still have;
                    // naming the homes and their worlds is the only answer they can act on.
                    showError(user.getBase(), new TranslatableException("homesWorldNotLoaded",
                            describeUnloadedHomes(finalPlayer, homes)), commandLabel);
                } else if (homes.size() == 1 && finalPlayer.equals(user)) {
                    try {
                        goHome(user, finalPlayer, homes.get(0), charge, getNewExceptionFuture(user.getSource(), commandLabel));
                    } catch (final Exception exception) {
                        showError(user.getBase(), exception, commandLabel);
                    }
                } else {
                    final List<String> shown = new ArrayList<>();
                    for (final String home : homes) {
                        if (visibleHome(user, finalPlayer, home)) {
                            shown.add(home);
                        }
                    }
                    if (shown.isEmpty()) {
                        showError(user.getBase(), new TranslatableException("noPerm",
                                firstHiddenWorldNode(user, finalPlayer, homes)), commandLabel);
                        return;
                    }
                    final int count = shown.size();
                    if (user.isAuthorized("essence.home.bed")) {
                        if (bed != null) {
                            shown.add(user.playerTl("bed"));
                        } else {
                            shown.add(user.playerTl("bedNull"));
                        }
                    }
                    user.sendTl("homes", AdventureUtil.parsed(StringUtil.joinList(shown)), count, getHomeLimit(finalPlayer));
                }
            });
            if (!player.getBase().isOnline() || player.getBase() instanceof OfflinePlayerStub) {
                message.complete(null);
                return;
            }
            PaperLib.getBedSpawnLocationAsync(player.getBase(), true).whenComplete(
                    (bed, failure) -> message.complete(failure == null ? bed : null));
        }
        throw new NoChargeException();
    }

    /**
     * Whether the viewer may see one of the owner's homes in a listing: the same world node
     * {@code /home <name>} requires while {@code world-home-permissions} is on.
     */
    private boolean visibleHome(final User viewer, final User owner, final String home) {
        if (!ess.getSettings().isWorldHomePermissions()) {
            return true;
        }
        final Location location = owner.getHome(home);
        if (location == null || location.getWorld() == null || viewer.getWorld() == location.getWorld()) {
            return true;
        }
        return viewer.isAuthorized("essence.worlds." + location.getWorld().getName());
    }

    /** The world node a denied home names in the refusal, or the home node when none can be blamed. */
    private String firstHiddenWorldNode(final User viewer, final User owner, final List<String> homes) {
        for (final String home : homes) {
            if (!visibleHome(viewer, owner, home)) {
                final Location location = owner.getHome(home);
                if (location != null && location.getWorld() != null) {
                    return "essence.worlds." + location.getWorld().getName();
                }
            }
        }
        return "essence.home";
    }

    private String getHomeLimit(final User player) {
        if (!player.getBase().isOnline()) {
            return "?";
        }
        if (ess.getSettings().hasUnlimitedHomes(player)) {
            return "*";
        }
        return Integer.toString(ess.getSettings().getHomeLimit(player));
    }

    /**
     * Names up to three of the player's homes together with the world each one is recorded in.
     *
     * <p>{@link User#getHome} answers null for a home whose world is not loaded, and the homes listing carries names
     * only, so neither can tell the player which world has to come back. {@code UserData#getHomeWorld} reads the
     * recorded name without resolving it, which is what this list is built from.</p>
     */
    private static String describeUnloadedHomes(final User player, final List<String> homes) {
        final List<String> described = new ArrayList<>(3);
        for (final String home : homes) {
            if (described.size() == 3) {
                break;
            }
            final String world = player.getHomeWorld(home);
            described.add(world == null || world.isEmpty() ? home : home + " (" + world + ")");
        }
        return StringUtil.joinList(described);
    }

    private void goHome(final User user, final User player, final String home, final Trade charge, final CompletableFuture<Boolean> future) throws Exception {
        if (home.length() < 1) {
            throw new NotEnoughArgumentsException();
        }
        final Location loc = player.getHome(home);
        if (loc == null) {
            // A home whose world is not loaded resolves to nothing, and the usage line would send the player
            // looking for a home that is still set. Name the world instead, as /spawn does for its own warp.
            final String world = player.getHomeWorld(home);
            if (world != null) {
                throw new TranslatableException("homeWorldNotLoaded", home, world);
            }
            throw new NotEnoughArgumentsException();
        }
        if (user.getWorld() != loc.getWorld() && ess.getSettings().isWorldHomePermissions() && !user.isAuthorized("essence.worlds." + loc.getWorld().getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + loc.getWorld().getName());
        }
        final UserTeleportHomeEvent event = new UserTeleportHomeEvent(user, home, loc, UserTeleportHomeEvent.HomeType.HOME);
        user.getServer().getPluginManager().callEvent(event);
        if (!event.isCancelled()) {
            user.getAsyncTeleport().teleport(loc, charge, TeleportCause.COMMAND, future);
            MetricsAccess.increment(ess, MetricsCatalog.TELEPORT_PREFIX + "home");
            future.thenAccept(success -> {
                if (success) {
                    user.sendTl("teleportHome", home);
                }
            });
        } else {
            user.sendTl("cancelledByAPlugin");
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        final boolean canVisitOthers = user.isAuthorized("essence.home.others");
        final boolean canVisitBed = user.isAuthorized("essence.home.bed");
        if (args.length == 1) {
            final List<String> homes = new ArrayList<>();
            for (final String home : user.getHomes()) {
                if (visibleHome(user, user, home)) {
                    homes.add(home);
                }
            }
            if (canVisitBed) {
                homes.add("bed");
            }
            if (canVisitOthers) {
                final int sepIndex = args[0].indexOf(':');
                if (sepIndex < 0) {
                    getPlayers(user).forEach(player -> homes.add(player + ":"));
                } else {
                    final String namePart = args[0].substring(0, sepIndex);
                    final User otherUser;
                    try {
                        otherUser = getPlayer(server, new String[] {namePart}, 0, true, true);
                    } catch (final Exception ex) {
                        return homes;
                    }
                    for (final String home : otherUser.getHomes()) {
                        if (visibleHome(user, otherUser, home)) {
                            homes.add(namePart + ":" + home);
                        }
                    }
                    if (canVisitBed) {
                        homes.add(namePart + ":bed");
                    }
                }
            }
            return homes;
        } else {
            return Collections.emptyList();
        }
    }
}
