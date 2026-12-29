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
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Turns PvP on or off for one world. */
public class Commandpvp extends EssenceCommand {

    private static final String BASE_NODE = "essence.pvp";
    private static final String ADMIN_NODE = "essence.pvp.admin";

    public Commandpvp() {
        super("pvp");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        if (!sender.isAuthorized(ADMIN_NODE) && !sender.isAuthorized(BASE_NODE)) {
            throw new TranslatableException("noPerm", ADMIN_NODE);
        }
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }
        final World world = server.getWorld(args[0]);
        if (world == null) {
            throw new TranslatableException("pvpUnknownWorld", args[0]);
        }
        final String state = args[1].toLowerCase(Locale.ENGLISH);
        final boolean on;
        if ("on".equals(state) || "true".equals(state)) {
            on = true;
        } else if ("off".equals(state) || "false".equals(state)) {
            on = false;
        } else {
            throw new TranslatableException("pvpInvalidState", args[1]);
        }
        try {
            ((Essence) this.ess).getPvp().setWorld(world.getName(), on);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("pvpWriteRefused", refused.getMessage());
        }
        sender.sendTl(on ? "pvpSetOn" : "pvpSetOff", world.getName());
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
            return new ArrayList<>(Arrays.asList("on", "off"));
        }
        return Collections.emptyList();
    }
}
