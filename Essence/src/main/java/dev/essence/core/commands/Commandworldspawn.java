/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.perworld.WorldSpawns;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Sets, clears and reports a world's stored spawn point. */
public class Commandworldspawn extends EssenceCommand {

    public Commandworldspawn() {
        super("worldspawn");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        final WorldSpawns spawns = ((Essence) this.ess).getWorldSpawns();
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        if ("set".equals(action)) {
            if (!sender.isPlayer()) {
                throw new TranslatableException("consoleCannotUseCommand");
            }
            final Location at = sender.getPlayer().getLocation();
            final World world = this.world(server, sender, args, 1);
            final Location target = world.equals(at.getWorld()) ? at : world.getSpawnLocation();
            try {
                spawns.setSpawn(world.getName(), target);
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("perworldWriteRefused", refused.getMessage());
            }
            sender.sendTl("worldspawnSet", world.getName(),
                    Math.round(target.getX()), Math.round(target.getY()), Math.round(target.getZ()));
            return;
        }
        if ("clear".equals(action)) {
            final World world = this.world(server, sender, args, 1);
            try {
                if (!spawns.clearSpawn(world.getName())) {
                    sender.sendTl("worldspawnNone", world.getName());
                    return;
                }
            } catch (final IllegalStateException refused) {
                throw new TranslatableException("perworldWriteRefused", refused.getMessage());
            }
            sender.sendTl("worldspawnCleared", world.getName());
            return;
        }
        if ("info".equals(action)) {
            final World world = this.world(server, sender, args, 1);
            final Location stored = spawns.spawn(world.getName());
            if (stored == null) {
                sender.sendTl("worldspawnNone", world.getName());
                return;
            }
            sender.sendTl("worldspawnInfo", world.getName(),
                    stored.getBlockX(), stored.getBlockY(), stored.getBlockZ());
            return;
        }
        throw new NotEnoughArgumentsException();
    }

    private World world(final Server server, final CommandSource sender, final String[] args, final int index)
            throws TranslatableException {
        final String worldName;
        if (args.length > index) {
            worldName = args[index];
        } else if (sender.isPlayer()) {
            worldName = sender.getPlayer().getWorld().getName();
        } else {
            throw new TranslatableException("perworldUnknownWorld", "");
        }
        final World world = server.getWorld(worldName);
        if (world == null) {
            throw new TranslatableException("perworldUnknownWorld", worldName);
        }
        return world;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel,
                                                 final String[] args) {
        if (args.length == 1) {
            return new ArrayList<>(Arrays.asList("set", "clear", "info"));
        }
        if (args.length == 2) {
            final List<String> names = new ArrayList<>();
            for (final World world : server.getWorlds()) {
                names.add(world.getName());
            }
            return names;
        }
        return Collections.emptyList();
    }
}
