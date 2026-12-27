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
import dev.essence.core.events.EssenceEvent;
import dev.essence.core.events.Events;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/** Lists the random events and starts one on demand. */
public class Commandevents extends EssenceCommand {

    private static final String START_NODE = "essence.events.start";

    public Commandevents() {
        super("events");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        final Events events = ((Essence) this.ess).getEvents();
        if (args.length == 0 || "list".equalsIgnoreCase(args[0])) {
            if (events.events().isEmpty()) {
                sender.sendTl("eventsNone");
                return;
            }
            final List<String> names = new ArrayList<>();
            for (final EssenceEvent event : events.events().values()) {
                names.add(event.getId() + " (" + event.getType().name().toLowerCase(Locale.ENGLISH)
                        + (event.isEnabled() ? "" : ", off") + ")");
            }
            sender.sendTl("eventsList", String.join(", ", names));
            return;
        }
        if ("start".equalsIgnoreCase(args[0])) {
            if (!sender.isAuthorized(START_NODE)) {
                throw new TranslatableException("noPerm", START_NODE);
            }
            if (args.length != 2) {
                throw new NotEnoughArgumentsException();
            }
            final EssenceEvent event = events.get(args[1]);
            if (event == null) {
                throw new TranslatableException("eventsUnknown", args[1]);
            }
            final Location landing = events.start(event.getId(), new Random());
            if (landing == null) {
                throw new TranslatableException("eventsNoWorld");
            }
            sender.sendTl("eventsStarted", event.getId(), landing.getWorld().getName(),
                    landing.getBlockX(), landing.getBlockZ());
            return;
        }
        throw new TranslatableException("eventsUnknown", args[0]);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel,
                                                 final String[] args) {
        final Events events = ((Essence) this.ess).getEvents();
        if (args.length == 1) {
            return new ArrayList<>(java.util.Arrays.asList("list", "start"));
        }
        if (args.length == 2 && "start".equalsIgnoreCase(args[0])) {
            return new ArrayList<>(events.events().keySet());
        }
        return Collections.emptyList();
    }
}
