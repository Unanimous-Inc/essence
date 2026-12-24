package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class Commandtpall extends EssenceCommand {
    public Commandtpall() {
        super("tpall");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            if (sender.isPlayer()) {
                teleportAllPlayers(server, sender, ess.getUser(sender.getPlayer()), commandLabel);
                return;
            }
            throw new NotEnoughArgumentsException();
        }

        final User target = getPlayer(server, sender, args, 0);
        teleportAllPlayers(server, sender, target, commandLabel);
    }

    private void teleportAllPlayers(final Server server, final CommandSource sender, final User target, final String label) {
        sender.sendTl("teleportAll");
        final Location loc = target.getLocation();
        final String destinationNode = "essence.worlds." + target.getWorld().getName();
        final boolean gatedByWorld = ess.getSettings().isWorldTeleportPermissions();
        final List<String> travelled = new ArrayList<>();
        final List<String> skipped = new ArrayList<>();
        final List<CompletableFuture<Boolean>> moves = new ArrayList<>();
        int selected = 0;
        for (final User player : ess.getOnlineUsers()) {
            if (target == player) {
                continue;
            }
            selected++;
            // The node belongs to the player who travels, not to the player whose location is the destination and not to
            // whoever asked for the sweep: an operator sending the server somewhere cannot stand in for a mover's grant.
            if (gatedByWorld && target.getWorld() != player.getWorld() && !player.isAuthorized(destinationNode)) {
                skipped.add(player.getName());
                continue;
            }
            final CompletableFuture<Boolean> move = getNewTeleportFuture(player, sender, label);
            moves.add(move);
            travelled.add(player.getName());
            player.getAsyncTeleport().now(loc, false, TeleportCause.COMMAND, move);
        }
        recount(selected, skipped, travelled, moves, sender);
    }

    /**
     * Says what the run did once every move it started has finished.
     *
     * <p>The count follows the future rather than the loop: a mover the server refused stayed where they were, and a
     * sweep that announced them as teleported would be describing a move nobody made. The sentence is only read after
     * the last move settles, so each number in it is a fact about this run.</p>
     */
    private void recount(final int selected, final List<String> skipped, final List<String> travelled, final List<CompletableFuture<Boolean>> moves, final CommandSource sender) {
        // handle() rather than thenRun(): a mover whose teleport future fails exceptionally leaves allOf failed, and a
        // thenRun continuation would never run, so the sweep would report nothing about anyone.
        CompletableFuture.allOf(moves.toArray(new CompletableFuture[0])).handle((ignored, failure) -> null).thenRun(() -> sendOnPrimaryThread(() -> {
            final List<String> refused = new ArrayList<>();
            int teleported = 0;
            for (int index = 0; index < moves.size(); index++) {
                if (Boolean.TRUE.equals(moves.get(index).getNow(Boolean.FALSE))) {
                    teleported++;
                } else {
                    refused.add(travelled.get(index));
                }
            }
            if (!skipped.isEmpty()) {
                sender.sendTl("teleportAllSkipped", teleported, selected, String.join(", ", skipped));
            }
            if (!refused.isEmpty()) {
                sender.sendTl("teleportAllRefused", refused.size(), moves.size(), String.join(", ", refused));
            }
        }));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
