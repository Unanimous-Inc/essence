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
import dev.essence.core.perworld.GameRules;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Changes a whitelisted boolean game rule in one world. */
public class Commandgamerule extends EssenceCommand {

    public Commandgamerule() {
        super("gamerule");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        if (args.length != 3) {
            throw new NotEnoughArgumentsException();
        }
        final World world = server.getWorld(args[0]);
        if (world == null) {
            throw new TranslatableException("perworldUnknownWorld", args[0]);
        }
        if (!GameRules.isKnown(args[1])) {
            throw new TranslatableException("perworldUnknownRule", args[1]);
        }
        if (!GameRules.apply(world, args[1], args[2])) {
            throw new TranslatableException("perworldInvalidValue", args[2]);
        }
        sender.sendTl("perworldRuleSet", args[1], world.getName(), args[2].toLowerCase(java.util.Locale.ENGLISH));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel,
                                                 final String[] args) {
        if (args.length == 1) {
            final List<String> names = new ArrayList<>();
            for (final World world : server.getWorlds()) {
                names.add(world.getName());
            }
            return names;
        }
        if (args.length == 2) {
            return GameRules.names();
        }
        if (args.length == 3) {
            return new ArrayList<>(java.util.Arrays.asList("true", "false"));
        }
        return Collections.emptyList();
    }
}
