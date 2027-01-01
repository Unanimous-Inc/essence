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
import dev.essence.core.holograms.Hologram;
import dev.essence.core.holograms.Holograms;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Creates, edits, permission-gates and lists the floating-text holograms. */
public class Commandhologram extends EssenceCommand {

    private static final String ADMIN_NODE = "essence.hologram.admin";
    private static final List<String> ACTIONS = Arrays.asList(
            "create", "delete", "move", "addline", "setline", "removeline", "permission", "list", "info", "reload");
    private static final List<String> ADMIN_ACTIONS = Arrays.asList(
            "create", "delete", "move", "addline", "setline", "removeline", "permission", "reload");

    public Commandhologram() {
        super("hologram");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        final Holograms holograms = ((Essence) this.ess).getHolograms();
        final String action = args[0].toLowerCase(Locale.ENGLISH);

        if ("list".equals(action)) {
            final List<Hologram> entries = new ArrayList<>(holograms.all().values());
            if (entries.isEmpty()) {
                sender.sendTl("hologramListEmpty");
                return;
            }
            sender.sendTl("hologramList", entries.size());
            for (final Hologram entry : entries) {
                sender.sendTl("hologramListEntry", entry.getId(), entry.getLines().size());
            }
            return;
        }

        if ("info".equals(action)) {
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Hologram entry = holograms.get(args[1]);
            if (entry == null) {
                throw new TranslatableException("hologramMissing", args[1]);
            }
            sender.sendTl("hologramInfoWorld", entry.getWorld());
            sender.sendTl("hologramInfoLocation", format(entry.getX()), format(entry.getY()), format(entry.getZ()));
            sender.sendTl("hologramInfoPermission",
                    entry.getPermission().isEmpty() ? sender.tl("hologramInfoPermissionNone") : entry.getPermission());
            for (final String line : entry.getLines()) {
                sender.sendMessage(line);
            }
            return;
        }

        if ("reload".equals(action)) {
            requireAdmin(sender);
            holograms.reloadConfig();
            sender.sendTl("hologramReloaded", holograms.all().size());
            return;
        }

        if ("create".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Location location = requirePlayer(sender, commandLabel);
            final String id = args[1].toLowerCase(Locale.ENGLISH);
            if (!Holograms.isValidId(id)) {
                throw new TranslatableException("hologramBadId", args[1]);
            }
            if (holograms.exists(id)) {
                throw new TranslatableException("hologramExists", id);
            }
            holograms.create(id, location, line(args, 2), "");
            sender.sendTl("hologramCreated", id);
            return;
        }

        if ("delete".equals(action)) {
            requireAdmin(sender);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            if (!holograms.exists(args[1])) {
                throw new TranslatableException("hologramMissing", args[1]);
            }
            holograms.delete(args[1]);
            sender.sendTl("hologramDeleted", args[1]);
            return;
        }

        if ("move".equals(action)) {
            requireAdmin(sender);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Location location = requirePlayer(sender, commandLabel);
            if (!holograms.exists(args[1])) {
                throw new TranslatableException("hologramMissing", args[1]);
            }
            holograms.move(args[1], location);
            sender.sendTl("hologramMoved", args[1]);
            return;
        }

        if ("addline".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Hologram entry = requireHologram(holograms, args[1]);
            if (entry.getLines().size() >= holograms.maxLines()) {
                throw new TranslatableException("hologramTooManyLines", holograms.maxLines());
            }
            holograms.addLine(args[1], line(args, 2));
            sender.sendTl("hologramLineAdded", entry.getId());
            return;
        }

        if ("setline".equals(action)) {
            requireAdmin(sender);
            if (args.length < 4) {
                throw new NotEnoughArgumentsException();
            }
            final Hologram entry = requireHologram(holograms, args[1]);
            final int index = lineIndex(args[2], entry);
            holograms.setLine(args[1], index, line(args, 3));
            sender.sendTl("hologramLineSet", entry.getId(), index + 1);
            return;
        }

        if ("removeline".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Hologram entry = requireHologram(holograms, args[1]);
            if (entry.getLines().size() <= 1) {
                throw new TranslatableException("hologramLastLine", entry.getId());
            }
            final int index = lineIndex(args[2], entry);
            holograms.removeLine(args[1], index);
            sender.sendTl("hologramLineRemoved", entry.getId(), index + 1);
            return;
        }

        if ("permission".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Hologram entry = requireHologram(holograms, args[1]);
            final String node = args[2];
            if ("none".equalsIgnoreCase(node) || "-".equals(node)) {
                holograms.setPermission(args[1], "");
                sender.sendTl("hologramPermissionCleared", entry.getId());
            } else {
                holograms.setPermission(args[1], node);
                sender.sendTl("hologramPermissionSet", entry.getId(), node);
            }
            return;
        }

        throw new NotEnoughArgumentsException();
    }

    private void requireAdmin(final CommandSource sender) throws TranslatableException {
        if (!sender.isAuthorized(ADMIN_NODE)) {
            throw new TranslatableException("noPerm", ADMIN_NODE);
        }
    }

    private Location requirePlayer(final CommandSource sender, final String commandLabel) throws TranslatableException {
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", commandLabel);
        }
        return sender.getPlayer().getLocation();
    }

    private static Hologram requireHologram(final Holograms holograms, final String id) throws TranslatableException {
        final Hologram entry = holograms.get(id);
        if (entry == null) {
            throw new TranslatableException("hologramMissing", id);
        }
        return entry;
    }

    private static int lineIndex(final String arg, final Hologram entry) throws TranslatableException {
        final int line;
        try {
            line = Integer.parseInt(arg);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("hologramBadLine", entry.getId(), arg);
        }
        if (line < 1 || line > entry.getLines().size()) {
            throw new TranslatableException("hologramBadLine", entry.getId(), arg);
        }
        return line - 1;
    }

    private static String line(final String[] args, final int start) {
        return getFinalArg(args, start).trim();
    }

    private static String format(final double value) {
        return String.format(Locale.ENGLISH, "%.2f", value);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        final boolean admin = sender.isAuthorized(ADMIN_NODE);
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            for (final String action : ACTIONS) {
                if (admin || !ADMIN_ACTIONS.contains(action)) {
                    options.add(action);
                }
            }
            return options;
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        if (args.length == 2) {
            if ("create".equals(action)) {
                return Collections.emptyList();
            }
            if (!admin && ADMIN_ACTIONS.contains(action)) {
                return Collections.emptyList();
            }
            return hologramIds();
        }
        if (args.length == 3 && ("setline".equals(action) || "removeline".equals(action))) {
            return admin ? lineNumbers(args[1]) : Collections.emptyList();
        }
        return Collections.emptyList();
    }

    private List<String> hologramIds() {
        final Holograms holograms = ((Essence) this.ess).getHolograms();
        return holograms == null ? Collections.<String>emptyList() : new ArrayList<>(holograms.all().keySet());
    }

    private List<String> lineNumbers(final String id) {
        final Holograms holograms = ((Essence) this.ess).getHolograms();
        final Hologram entry = holograms == null ? null : holograms.get(id);
        if (entry == null) {
            return Collections.emptyList();
        }
        final List<String> numbers = new ArrayList<>();
        for (int index = 1; index <= entry.getLines().size(); index++) {
            numbers.add(String.valueOf(index));
        }
        return numbers;
    }
}
