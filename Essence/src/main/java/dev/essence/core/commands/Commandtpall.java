package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
        int selected = 0;
        int teleported = 0;
        final List<String> skipped = new ArrayList<>();
        for (final User player : ess.getOnlineUsers()) {
            if (target == player) {
                continue;
            }
            selected++;
            if (sender.getSender().equals(target.getBase()) && target.getWorld() != player.getWorld() && ess.getSettings().isWorldTeleportPermissions() && !target.isAuthorized("essence.worlds." + target.getWorld().getName())) {
                skipped.add(player.getName());
                continue;
            }
            player.getAsyncTeleport().now(loc, false, TeleportCause.COMMAND, getNewTeleportFuture(player, sender, label));
            teleported++;
        }
        if (!skipped.isEmpty()) {
            sender.sendTl("teleportAllSkipped", teleported, selected, String.join(", ", skipped));
        }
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
