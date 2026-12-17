package dev.essence.core.commands;

import dev.essence.core.Trade;
import dev.essence.core.User;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.Collections;
import java.util.List;

public class Commandworld extends EssenceCommand {
    public Commandworld() {
        super("world");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final World world;

        if (args.length < 1) {
            World nether = null;

            final List<World> worlds = server.getWorlds();

            for (final World world2 : worlds) {
                if (world2.getEnvironment() == World.Environment.NETHER) {
                    nether = world2;
                    break;
                }
            }
            if (nether == null) {
                // There is nowhere to switch to. Answering with silence left the player unable to tell this apart
                // from a teleport that had already happened, so the missing nether world is a refusal like any other.
                throw new TranslatableException("worldNoNether");
            }
            world = user.getWorld() == nether ? worlds.get(0) : nether;
        } else {
            final String worldName = getFinalArg(args, 0);
            world = ess.getWorld(worldName);
            if (world == null) {
                // Essence#getWorld answers nothing for a name this server does not have and for an index past the
                // loaded list, and a world that exists on disk but is not loaded is indistinguishable from a typo
                // here: name the argument so the sender can tell which of those they hit.
                user.sendTl("worldNotFound", worldName);
                user.sendTl("possibleWorlds", server.getWorlds().size() - 1);
                user.sendTl("typeWorldName");
                throw new NoChargeException();
            }
        }

        if (ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + world.getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + world.getName());
        }

        final double factor;
        if (user.getWorld().getEnvironment() == World.Environment.NETHER && world.getEnvironment() == World.Environment.NORMAL) {
            factor = 8.0;
        } else if (user.getWorld().getEnvironment() == World.Environment.NORMAL && world.getEnvironment() == World.Environment.NETHER) {
            factor = 1.0 / 8.0;
        } else {
            factor = 1.0;
        }

        final Location loc = user.getLocation();
        final Location target = new Location(world, loc.getBlockX() * factor + .5, loc.getBlockY(), loc.getBlockZ() * factor + .5);

        final Trade charge = new Trade(this.getName(), ess);
        charge.isAffordableFor(user);
        user.getAsyncTeleport().teleport(target, charge, TeleportCause.COMMAND, getNewExceptionFuture(user.getSource(), commandLabel));

        throw new NoChargeException();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> worlds = Lists.newArrayList();
            for (final World world : server.getWorlds()) {
                if (ess.getSettings().isWorldTeleportPermissions() && !user.isAuthorized("essence.worlds." + world.getName())) {
                    continue;
                }
                worlds.add(world.getName());
            }
            return worlds;
        } else {
            return Collections.emptyList();
        }
    }
}
