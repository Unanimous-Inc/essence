package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.RandomTeleport;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserRandomTeleportEvent;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class Commandtpr extends EssenceCommand {

    public Commandtpr() {
        super("tpr");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final Trade charge = new Trade(this.getName(), ess);
        charge.isAffordableFor(user);
        final RandomTeleport randomTeleport = ess.getRandomTeleport();

        final String randomLocationName;
        final User target;
        if (args.length == 0) {
            // No arguments provided, use the default random teleport location
            randomLocationName = randomTeleport.getDefaultLocation().replace("{world}", user.getLocation().getWorld().getName());
            target = user;
        } else {
            // Use the first argument as the location name
            randomLocationName = args[0];
            if (!randomTeleport.hasLocation(randomLocationName)) {
                throw new TranslatableException("tprNotExist");
            }

            if (randomTeleport.isPerLocationPermission() && !user.isAuthorized("essence.tpr.location." + randomLocationName)) {
                throw new TranslatableException("tprNoPermission");
            }

            if (args.length > 1) {
                if (!user.isAuthorized("essence.tpr.others")) {
                    // Falling through ran the random teleport for the sender: the name was discarded and the caller
                    // was told tprSuccess about the wrong account.
                    throw new TranslatableException("noPerm", "essence.tpr.others");
                }
                target = getPlayer(server, user, args, 1);
            } else {
                target = user;
            }
        }

        // A location whose world is not loaded has no centre: refuse it rather than teleport to another world.
        final Location center = randomTeleport.getCenter(randomLocationName);
        if (center == null) {
            throw new TranslatableException("tprWorldNotLoaded", randomLocationName);
        }

        final UserRandomTeleportEvent event = new UserRandomTeleportEvent(target, randomLocationName, center, randomTeleport.getMinRange(randomLocationName), randomTeleport.getMaxRange(randomLocationName));
        server.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            user.sendTl("cancelledByAPlugin");
            return;
        }

        target.sendTl("tprSuccess");

        final CompletableFuture<Location> lookup = event.isModified() ? randomTeleport.getRandomLocation(event.getCenter(), event.getMinRange(), event.getMaxRange()) : randomTeleport.getRandomLocation(randomLocationName);
        lookup.thenAccept(location -> {
            final CompletableFuture<Boolean> future = getNewTeleportFuture(target, user.getSource(), commandLabel);
            future.thenAccept(success -> {
                if (success) {
                    this.sendOnPrimaryThread(() -> {
                        target.sendTl("tprSuccessDone");
                        if (target != user) {
                            user.sendTl("tprOtherUser", target.getDisplayName());
                        }
                    });
                } else if (target != user) {
                    // The traveller reads teleportRefused from the future; the operator who typed /tpr has no
                    // other signal that the player stayed where they were.
                    this.sendOnPrimaryThread(() -> user.sendTl("teleportRefused"));
                }
            });
            target.getAsyncTeleport().teleport(location, charge, PlayerTeleportEvent.TeleportCause.COMMAND, future);
        });
        lookup.exceptionally(failure -> {
            // The traveller already read tprSuccess: without this the lookup would end in silence, and the operator
            // who named the player would hear nothing either.
            this.sendOnPrimaryThread(() -> {
                target.sendTl("tprSignFailed");
                if (target != user) {
                    user.sendTl("tprSignFailed");
                }
            });
            return null;
        });
        throw new NoChargeException();
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final RandomTeleport randomTeleport = ess.getRandomTeleport();
        final User userToTeleport = getPlayer(server, sender, args, 1);

        // Validate the location name - only use if it exists and sender has permission
        final String potentialLocation = args[0];
        if (!randomTeleport.hasLocation(potentialLocation)) {
            throw new TranslatableException("tprNotExist");
        }

        final Location center = randomTeleport.getCenter(potentialLocation);
        if (center == null) {
            throw new TranslatableException("tprWorldNotLoaded", potentialLocation);
        }

        final UserRandomTeleportEvent event = new UserRandomTeleportEvent(userToTeleport, potentialLocation, center, randomTeleport.getMinRange(potentialLocation), randomTeleport.getMaxRange(potentialLocation));
        server.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            sender.sendTl("cancelledByAPlugin");
            return;
        }

        userToTeleport.sendTl("tprSuccess");
        final CompletableFuture<Location> lookup = event.isModified() ? randomTeleport.getRandomLocation(event.getCenter(), event.getMinRange(), event.getMaxRange()) : randomTeleport.getRandomLocation(potentialLocation);
        lookup.thenAccept(location -> {
            final CompletableFuture<Boolean> future = getNewTeleportFuture(userToTeleport, sender, commandLabel);
            future.thenAccept(success -> {
                if (success) {
                    this.sendOnPrimaryThread(() -> {
                        userToTeleport.sendTl("tprSuccessDone");
                        sender.sendTl("tprOtherUser", userToTeleport.getDisplayName());
                    });
                } else {
                    // The traveller reads teleportRefused from the future; the console that typed /tpr has no
                    // other signal that the player stayed where they were.
                    this.sendOnPrimaryThread(() -> sender.sendTl("teleportRefused"));
                }
            });
            userToTeleport.getAsyncTeleport().now(location, false, PlayerTeleportEvent.TeleportCause.COMMAND, future);
        });
        lookup.exceptionally(failure -> {
            // The traveller and the console already read tprSuccess: without this the lookup would end in silence.
            this.sendOnPrimaryThread(() -> {
                userToTeleport.sendTl("tprSignFailed");
                sender.sendTl("tprSignFailed");
            });
            return null;
        });
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        final RandomTeleport randomTeleport = ess.getRandomTeleport();
        if (args.length == 1) {
            if (randomTeleport.isPerLocationPermission()) {
                return randomTeleport.listLocations().stream().filter(name -> sender.isAuthorized("essence.tpr.location." + name)).collect(Collectors.toList());
            } else {
                return randomTeleport.listLocations();
            }
        } else if (args.length == 2 && sender.isAuthorized("essence.tpr.others")) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
