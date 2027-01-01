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
import dev.essence.core.npcs.Npc;
import dev.essence.core.npcs.Npcs;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Creates, edits, gives click commands and permission-gates the NPCs. */
public class Commandnpc extends EssenceCommand {

    private static final String ADMIN_NODE = "essence.npc.admin";
    private static final Map<String, String> SUBCOMMANDS = subcommands(
            "create", "<id> <name...>",
            "delete", "<id>",
            "move", "<id>",
            "rename", "<id> <name...>",
            "command", "<id> <command|none>",
            "permission", "<id> <node|none>",
            "skin", "<id> <player|none>",
            "list", "",
            "info", "<id>",
            "reload", "");
    private static final List<String> ACTIONS = new ArrayList<>(SUBCOMMANDS.keySet());
    private static final List<String> ADMIN_ACTIONS = Arrays.asList(
            "create", "delete", "move", "rename", "command", "permission", "skin", "reload");

    public Commandnpc() {
        super("npc");
    }

    @Override
    public Map<String, String> getSubcommands() {
        return SUBCOMMANDS;
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        final Npcs npcs = ((Essence) this.ess).getNpcs();
        final String action = args[0].toLowerCase(Locale.ENGLISH);

        if ("list".equals(action)) {
            final List<Npc> entries = new ArrayList<>(npcs.all().values());
            if (entries.isEmpty()) {
                sender.sendTl("npcListEmpty");
                return;
            }
            sender.sendTl("npcList", entries.size());
            for (final Npc entry : entries) {
                sender.sendTl("npcListEntry", entry.getId(), entry.getType().isEmpty()
                        ? npcs.defaultType().name() : entry.getType());
            }
            return;
        }

        if ("info".equals(action)) {
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Npc entry = requireNpc(npcs, args[1]);
            sender.sendTl("npcInfoWorld", entry.getWorld());
            sender.sendTl("npcInfoLocation", format(entry.getX()), format(entry.getY()), format(entry.getZ()));
            sender.sendTl("npcInfoType", entry.getType().isEmpty() ? npcs.defaultType().name() : entry.getType());
            sender.sendTl("npcInfoCommand",
                    entry.getCommand().isEmpty() ? sender.tl("npcInfoCommandNone") : entry.getCommand());
            sender.sendTl("npcInfoPermission",
                    entry.getPermission().isEmpty() ? sender.tl("npcInfoPermissionNone") : entry.getPermission());
            final String skin = !entry.hasSkin()
                    ? sender.tl("npcInfoSkinNone")
                    : (entry.getSkin().isEmpty() ? sender.tl("npcInfoSkinTexture") : entry.getSkin());
            sender.sendTl("npcInfoSkin", skin);
            return;
        }

        if ("reload".equals(action)) {
            requireAdmin(sender);
            npcs.reloadConfig();
            sender.sendTl("npcReloaded", npcs.all().size());
            return;
        }

        if ("create".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Location location = requirePlayer(sender, commandLabel);
            final String id = args[1].toLowerCase(Locale.ENGLISH);
            if (!Npcs.isValidId(id)) {
                throw new TranslatableException("npcBadId", args[1]);
            }
            if (npcs.exists(id)) {
                throw new TranslatableException("npcExists", id);
            }
            npcs.create(id, location, line(args, 2));
            sender.sendTl("npcCreated", id);
            return;
        }

        if ("delete".equals(action)) {
            requireAdmin(sender);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            if (!npcs.exists(args[1])) {
                throw new TranslatableException("npcMissing", args[1]);
            }
            npcs.delete(args[1]);
            sender.sendTl("npcDeleted", args[1]);
            return;
        }

        if ("move".equals(action)) {
            requireAdmin(sender);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Location location = requirePlayer(sender, commandLabel);
            if (!npcs.exists(args[1])) {
                throw new TranslatableException("npcMissing", args[1]);
            }
            npcs.move(args[1], location);
            sender.sendTl("npcMoved", args[1]);
            return;
        }

        if ("rename".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Npc entry = requireNpc(npcs, args[1]);
            npcs.rename(args[1], line(args, 2));
            sender.sendTl("npcRenamed", entry.getId());
            return;
        }

        if ("command".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Npc entry = requireNpc(npcs, args[1]);
            final String command = line(args, 2);
            if ("none".equalsIgnoreCase(command) || "-".equals(command)) {
                npcs.setCommand(args[1], "");
                sender.sendTl("npcCommandCleared", entry.getId());
            } else {
                npcs.setCommand(args[1], command);
                sender.sendTl("npcCommandSet", entry.getId(), command);
            }
            return;
        }

        if ("permission".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Npc entry = requireNpc(npcs, args[1]);
            final String node = args[2];
            if ("none".equalsIgnoreCase(node) || "-".equals(node)) {
                npcs.setPermission(args[1], "");
                sender.sendTl("npcPermissionCleared", entry.getId());
            } else {
                npcs.setPermission(args[1], node);
                sender.sendTl("npcPermissionSet", entry.getId(), node);
            }
            return;
        }

        if ("skin".equals(action)) {
            requireAdmin(sender);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final Npc entry = requireNpc(npcs, args[1]);
            final String target = args[2];
            if ("none".equalsIgnoreCase(target) || "-".equals(target)) {
                npcs.setSkin(args[1], "");
                sender.sendTl("npcSkinCleared", entry.getId());
            } else {
                npcs.setSkin(args[1], target);
                sender.sendTl("npcSkinSet", entry.getId(), target);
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

    private static Npc requireNpc(final Npcs npcs, final String id) throws TranslatableException {
        final Npc entry = npcs.get(id);
        if (entry == null) {
            throw new TranslatableException("npcMissing", id);
        }
        return entry;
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
            return npcIds();
        }
        return Collections.emptyList();
    }

    private List<String> npcIds() {
        final Npcs npcs = ((Essence) this.ess).getNpcs();
        return npcs == null ? Collections.<String>emptyList() : new ArrayList<>(npcs.all().keySet());
    }
}
