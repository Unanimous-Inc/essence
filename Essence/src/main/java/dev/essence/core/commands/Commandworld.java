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

import com.google.common.collect.Lists;
import dev.essence.api.v2.services.WorldEntry;
import dev.essence.api.v2.services.WorldSpawn;
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.Worlds;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigProblem;
import dev.essence.core.worlds.WorldFactory;
import dev.essence.core.worlds.WorldLifecycle;
import dev.essence.core.worlds.WorldReferences;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Switches between worlds, and manages them: list, info, tp, load, unload, create, delete and settings.
 *
 * <p>A bare {@code /world} and {@code /world <name>} keep the meaning they had. The sub-command names are checked
 * first, so a world whose name is one of them is only reachable through {@code /world tp}.</p>
 *
 * <p>Every command that takes something away refuses before it acts, and says which player or which stored setting is
 * in the way: the default world, a world players are standing in, and a world a warp, jail cell, random-teleport group
 * or home still points at. {@code -f} overrides those three refusals for an operator who has dealt with them; it does
 * not reach the last guard, because a deleted world's folder is moved to {@code plugins/Essence/worlds-trash/} rather
 * than erased, so the operation can still be undone by hand.</p>
 */
public class Commandworld extends EssenceCommand {
    /** The sub-commands, in the order tab completion and the help list them. */
    private static final List<String> SUB_COMMANDS = Collections.unmodifiableList(Arrays.asList(
            "list", "info", "tp", "load", "unload", "create", "delete", "settings"));
    /** What an operator adds to an unload or delete to act despite the refusals. */
    private static final String FORCE = "-f";
    /** The settings {@code /world settings} takes. */
    private static final List<String> SETTINGS = Collections.unmodifiableList(Arrays.asList(
            "gamemode", "difficulty", "pvp", "view-distance", "keep-spawn-loaded", "spawn"));

    /** How a world is created; replaced in tests so the success path runs without the server making one. */
    private WorldFactory factory = WorldFactory::withWorldCreator;

    public Commandworld() {
        super("world");
    }

    /**
     * Replaces the way this command creates a world.
     *
     * @param factory the factory to use
     */
    void setWorldFactory(final WorldFactory factory) {
        this.factory = factory;
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length > 0 && SUB_COMMANDS.contains(args[0].toLowerCase(Locale.ENGLISH))) {
            this.runSub(server, user.getSource(), args[0].toLowerCase(Locale.ENGLISH),
                    Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        this.switchWorld(server, user, commandLabel, args);
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length > 0 && SUB_COMMANDS.contains(args[0].toLowerCase(Locale.ENGLISH))) {
            this.runSub(server, sender, args[0].toLowerCase(Locale.ENGLISH),
                    Arrays.copyOfRange(args, 1, args.length));
            return;
        }
        throw new TranslatableException("onlyPlayers", commandLabel);
    }

    /**
     * The {@code /world} that was here before the sub-commands: switch to a world, or to the nether and back.
     *
     * @param server the server
     * @param user the player switching
     * @param commandLabel the label the command was run with
     * @param args the command arguments
     * @throws Exception when the world does not exist, or the teleport is refused
     */
    private void switchWorld(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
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

        this.requireWorldAccess(user.getSource(), world);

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
        user.getAsyncTeleport().teleport(target, charge, TeleportCause.COMMAND, getNewTeleportFuture(user, user.getSource(), commandLabel));
        throw new NoChargeException();
    }

    private void runSub(final Server server, final CommandSource sender, final String sub, final String[] args) throws Exception {
        switch (sub) {
            case "list":
                this.list(sender);
                return;
            case "info":
                this.info(sender, args);
                return;
            case "tp":
                this.teleport(server, sender, args);
                return;
            case "load":
                this.load(sender, args);
                return;
            case "unload":
                this.unload(sender, args);
                return;
            case "create":
                this.create(sender, args);
                return;
            case "delete":
                this.delete(sender, args);
                return;
            case "settings":
                this.settings(sender, args);
                return;
            default:
                throw new NotEnoughArgumentsException();
        }
    }

    private void list(final CommandSource sender) {
        final Worlds worlds = this.worlds();
        final List<String> names = new ArrayList<>();
        for (final World world : ess.getServer().getWorlds()) {
            names.add(world.getName());
        }
        for (final String recorded : worlds.getEntries().keySet()) {
            if (!names.contains(recorded)) {
                names.add(recorded);
            }
        }
        Collections.sort(names);

        sender.sendTl("worldListHeader", Integer.toString(names.size()));
        for (final String name : names) {
            final World world = ess.getServer().getWorld(name);
            final WorldEntry entry = worlds.getEntry(name);
            final World.Environment type = world != null ? world.getEnvironment()
                    : entry == null ? World.Environment.NORMAL : entry.type();
            final String loaded = sender.tl(world == null ? "worldListUnloaded" : "worldListLoaded");
            final String players = world == null ? "0" : Integer.toString(world.getPlayers().size());
            final String mark = name.equals(worlds.getDefaultWorldName()) ? sender.tl("worldListDefault") : "";
            sender.sendTl("worldListEntry", name, type.name(), loaded, players, mark);
        }
    }

    private void info(final CommandSource sender, final String[] args) throws TranslatableException {
        if (args.length < 1) {
            throw new TranslatableException("worldNameRequired");
        }
        final String name = args[0];
        final World world = ess.getServer().getWorld(name);
        final WorldEntry entry = this.worlds().getEntry(name);
        if (world == null && entry == null) {
            throw new TranslatableException("worldNotFound", name);
        }

        sender.sendTl("worldInfoHeader", name);
        if (entry != null) {
            sender.sendTl("worldInfoLine", "type", entry.type().name());
            sender.sendTl("worldInfoLine", "generator", entry.generator() == null ? "-" : entry.generator());
            sender.sendTl("worldInfoLine", "seed", entry.seed() == null ? "-" : entry.seed().toString());
        }
        sender.sendTl("worldInfoLine", "gamemode", entry != null && entry.settings().gamemode() != null
                ? entry.settings().gamemode().name() : unchanged());
        sender.sendTl("worldInfoLine", "enforce-gamemode",
                Boolean.toString(entry != null && entry.settings().gamemodeEnforced()));
        sender.sendTl("worldInfoLine", "difficulty", world != null ? world.getDifficulty().name()
                : entry != null && entry.settings().difficulty() != null ? entry.settings().difficulty().name() : unchanged());
        sender.sendTl("worldInfoLine", "pvp", world != null ? Boolean.toString(world.getPVP())
                : entry != null && entry.settings().pvp() != null ? entry.settings().pvp().toString() : unchanged());
        sender.sendTl("worldInfoLine", "view-distance", world != null ? Integer.toString(world.getViewDistance())
                : entry != null && entry.settings().viewDistance() >= 0 ? Integer.toString(entry.settings().viewDistance())
                : unchanged());
        sender.sendTl("worldInfoLine", "keep-spawn-loaded", entry != null && entry.keepSpawnLoadedSetting() != null
                ? entry.keepSpawnLoadedSetting().toString() : unchanged());
        sender.sendTl("worldInfoLine", "spawn", world != null ? describe(world.getSpawnLocation())
                : entry != null && entry.settings().spawn() != null ? describe(entry.settings().spawn()) : unchanged());
        sender.sendTl("worldInfoLine", "loaded", Boolean.toString(world != null));
        sender.sendTl("worldInfoLine", "default", Boolean.toString(name.equals(this.worlds().getDefaultWorldName())));
    }

    private void teleport(final Server server, final CommandSource sender, final String[] args) throws Exception {
        if (args.length < 2 || args.length == 3 || args.length == 4) {
            throw new TranslatableException("worldTpUsage");
        }
        final User target = this.getPlayer(server, sender, args[0]);
        if (sender.isPlayer() && !sender.getUser().getName().equalsIgnoreCase(target.getName())) {
            this.require(sender, "essence.world.others");
        }
        final World world = ess.getServer().getWorld(args[1]);
        if (world == null) {
            throw new TranslatableException("worldNotFound", args[1]);
        }
        // The node belongs to the player who would travel, not to whoever typed the command: /world tp <player>
        // <world> asked the operator's grant instead of the mover's.
        if (ess.getSettings().isWorldTeleportPermissions() && !target.isAuthorized("essence.worlds." + world.getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + world.getName());
        }

        final Location location;
        if (args.length >= 5) {
            try {
                location = new Location(world, Double.parseDouble(args[2]), Double.parseDouble(args[3]),
                        Double.parseDouble(args[4]));
            } catch (final NumberFormatException ex) {
                throw new NotEnoughArgumentsException(ex);
            }
        } else {
            location = world.getSpawnLocation();
        }
        final CompletableFuture<Boolean> future = getNewTeleportFuture(target, sender, "world");
        future.thenAccept(success -> {
            if (success) {
                this.sendOnPrimaryThread(() -> sender.sendTl("worldTpDone", target.getName(), world.getName()));
            } else if (!sender.isPlayer() || !sender.getUser().equals(target)) {
                // The traveller reads teleportRefused from the future; the operator who typed /world tp has no other
                // signal that the player stayed where they were.
                this.sendOnPrimaryThread(() -> sender.sendTl("teleportRefused"));
            }
        });
        if (sender.isPlayer()) {
            // The account that asks for the move pays for it: the trade used to ride on the moved player's own
            // AsyncTeleport, whose affordability check and charge both ran against that player, so an operator's
            // request emptied the traveller's balance. A console move is free, as it is for /spawn.
            sender.getUser().getAsyncTeleport().teleportPlayer(target, location, new Trade(this.getName(), ess), TeleportCause.COMMAND, future);
        } else {
            target.getAsyncTeleport().teleport(location, null, TeleportCause.COMMAND, future);
        }
    }

    private void load(final CommandSource sender, final String[] args) throws Exception {
        this.require(sender, "essence.world.load");
        if (args.length < 1) {
            throw new TranslatableException("worldNameRequired");
        }
        final World world = new WorldLifecycle(ess).load(args[0]);
        this.worlds().apply(world);
        sender.sendTl("worldLoaded", world.getName());
    }

    private void unload(final CommandSource sender, final String[] args) throws Exception {
        this.require(sender, "essence.world.unload");
        if (args.length < 1) {
            throw new TranslatableException("worldNameRequired");
        }
        final World world = ess.getServer().getWorld(args[0]);
        if (world == null) {
            throw new TranslatableException("worldNotLoaded", args[0]);
        }
        if (!force(args)) {
            this.refuseIfInUse(world);
        }
        new WorldLifecycle(ess).unload(world);
        sender.sendTl("worldUnloaded", world.getName());
    }

    private void create(final CommandSource sender, final String[] args) throws Exception {
        this.require(sender, "essence.world.create");
        if (args.length < 2) {
            throw new TranslatableException("worldCreateUsage");
        }
        final World.Environment type = readEnvironment(args[1]);
        final Long seed = args.length >= 3 ? Long.valueOf(args[2]) : null;
        final World world = new WorldLifecycle(ess, this.factory).create(args[0], type, seed);
        this.record(sender, world, type, seed);
        sender.sendTl("worldCreated", world.getName(), type.name());
    }

    private void delete(final CommandSource sender, final String[] args) throws Exception {
        this.require(sender, "essence.world.delete");
        if (args.length < 1) {
            throw new TranslatableException("worldNameRequired");
        }
        final String name = args[0];
        final World loaded = ess.getServer().getWorld(name);
        final File folder = loaded != null ? loaded.getWorldFolder()
                : new File(ess.getServer().getWorldContainer(), name);
        if (!folder.isDirectory()) {
            throw new TranslatableException("worldNotFound", name);
        }
        if (!force(args)) {
            this.refuseIfInUse(loaded != null ? loaded : null, name);
        }
        if (loaded != null) {
            new WorldLifecycle(ess).unload(loaded);
        }
        final File moved = new WorldLifecycle(ess).retire(name, folder);
        sender.sendTl("worldDeleted", name, moved.toString());
    }

    private void settings(final CommandSource sender, final String[] args) throws Exception {
        this.require(sender, "essence.world.settings");
        if (args.length < 2) {
            throw new TranslatableException("worldSettingsUsage");
        }
        final String worldName = args[0];
        final String key = args[1].toLowerCase(Locale.ENGLISH);
        if (!SETTINGS.contains(key)) {
            throw new TranslatableException("worldSettingUnknown", args[1]);
        }
        final String value = args.length >= 3 ? args[2] : null;
        if (value == null && !"spawn".equals(key)) {
            throw new TranslatableException("worldSettingsUsage");
        }
        final World world = ess.getServer().getWorld(worldName);
        final Location from = "spawn".equals(key) ? requireOwnPosition(sender, world) : null;
        try {
            this.worlds().setSetting(worldName, key, value == null ? "" : value, from);
        } catch (final ConfigCandidateException refused) {
            this.report(sender, refused);
            return;
        }
        if (world != null) {
            this.worlds().apply(world);
        }
        if ("gamemode".equals(key)) {
            this.replyGamemode(sender, worldName, value);
            return;
        }
        sender.sendTl("worldSettingChanged", key, worldName, "spawn".equals(key) ? describe(from) : value);
    }

    /**
     * Tells the sender what a {@code gamemode} edit did, including whether the world now enforces it.
     *
     * @param sender who ran the command
     * @param worldName the world that was edited
     * @param value the value typed, which is a gamemode name or {@code off}
     */
    private void replyGamemode(final CommandSource sender, final String worldName, final String value) {
        final String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty() || "off".equalsIgnoreCase(trimmed) || "UNCHANGED".equalsIgnoreCase(trimmed)) {
            sender.sendTl("worldGamemodeOff", worldName);
            return;
        }
        sender.sendTl("worldGamemodeSet", worldName, trimmed.toUpperCase(Locale.ENGLISH));
    }

    /**
     * Records the entry for a world the plugin has just created, so the file says what that world is.
     *
     * @param sender who to tell when the file cannot take it
     * @param world the world
     * @param type the environment it was created as
     * @param seed the seed it was created with
     */
    private void record(final CommandSource sender, final World world, final World.Environment type, final Long seed) {
        try {
            this.worlds().recordCreated(world.getName(), type, seed);
        } catch (final ConfigCandidateException refused) {
            this.report(sender, refused);
            return;
        }
        this.worlds().apply(world);
    }

    private void report(final CommandSource sender, final ConfigCandidateException refused) {
        for (final ConfigProblem problem : refused.problems()) {
            sender.sendTl("worldSettingRefused", problem.describe());
        }
    }

    private void refuseIfInUse(final World world) throws TranslatableException {
        this.refuseIfInUse(world, world.getName());
    }

    /**
     * Refuses to take a world away while something still depends on it, naming what.
     *
     * @param world the loaded world, or null when it is only a folder
     * @param name the world's name
     * @throws TranslatableException naming the player, or the settings, that are in the way
     */
    private void refuseIfInUse(final World world, final String name) throws TranslatableException {
        if (name.equals(this.worlds().getDefaultWorldName())) {
            throw new TranslatableException("worldIsDefault", name);
        }
        final int players = world == null ? 0 : world.getPlayers().size();
        if (players > 0) {
            throw new TranslatableException("worldHasPlayers", Integer.toString(players), name);
        }
        final List<String> references = new WorldReferences(ess).to(name);
        if (!references.isEmpty()) {
            throw new TranslatableException("worldReferenced", name, String.join("; ", references));
        }
    }

    private void require(final CommandSource sender, final String node) throws TranslatableException {
        if (!sender.isAuthorized(node)) {
            throw new TranslatableException("noPerm", node);
        }
    }

    private void requireWorldAccess(final CommandSource sender, final World world) throws TranslatableException {
        if (ess.getSettings().isWorldTeleportPermissions() && !sender.isAuthorized("essence.worlds." + world.getName())) {
            throw new TranslatableException("noPerm", "essence.worlds." + world.getName());
        }
    }

    private static World.Environment readEnvironment(final String written) throws TranslatableException {
        try {
            return World.Environment.valueOf(written.toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException unknown) {
            throw new TranslatableException("worldTypeUnknown", written);
        }
    }

    private static boolean force(final String[] args) {
        for (final String arg : args) {
            if (FORCE.equalsIgnoreCase(arg)) {
                return true;
            }
        }
        return false;
    }

    private static String unchanged() {
        return "unchanged";
    }

    private static String describe(final Location location) {
        if (location == null || location.getWorld() == null) {
            return "-";
        }
        return String.format(Locale.ENGLISH, "%.1f, %.1f, %.1f", location.getX(), location.getY(), location.getZ());
    }

    private static String describe(final WorldSpawn spawn) {
        return String.format(Locale.ENGLISH, "%.1f, %.1f, %.1f", spawn.x(), spawn.y(), spawn.z());
    }

    /**
     * The position a {@code spawn} setting takes, which is the operator's own and has to be in the world being set.
     *
     * @param sender who ran the command
     * @param world the world being set, or null when it is not loaded
     * @return the sender's position
     * @throws TranslatableException when the sender cannot name a position in that world
     */
    private Location requireOwnPosition(final CommandSource sender, final World world) throws TranslatableException {
        if (!sender.isPlayer() || world == null) {
            throw new TranslatableException("worldSpawnNeedsYou");
        }
        final Player player = sender.getPlayer();
        if (!player.getWorld().getName().equals(world.getName())) {
            throw new TranslatableException("worldSpawnNeedsYou");
        }
        return player.getLocation();
    }

    /**
     * @return the worlds store, which is the concrete class because this command writes the file as well as reading it
     */
    private Worlds worlds() {
        return ((Essence) ess).getWorlds();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>(SUB_COMMANDS);
            options.removeIf(sub -> !this.mayRun(sender, sub));
            options.addAll(this.worldNames(server));
            return options;
        }
        if (args.length == 2) {
            final String sub = args[0].toLowerCase(Locale.ENGLISH);
            if ("create".equals(sub)) {
                return Collections.emptyList();
            }
            if (SUB_COMMANDS.contains(sub)) {
                return this.worldNames(server);
            }
        }
        if (args.length == 3) {
            final String sub = args[0].toLowerCase(Locale.ENGLISH);
            if ("settings".equals(sub)) {
                return new ArrayList<>(SETTINGS);
            }
            if ("create".equals(sub)) {
                final List<String> types = Lists.newArrayList();
                for (final World.Environment environment : World.Environment.values()) {
                    types.add(environment.name());
                }
                return types;
            }
        }
        if (args.length == 4 && "settings".equals(args[0].toLowerCase(Locale.ENGLISH))) {
            final String setting = args[2].toLowerCase(Locale.ENGLISH);
            if ("gamemode".equals(setting)) {
                final List<String> modes = new ArrayList<>();
                for (final GameMode mode : GameMode.values()) {
                    modes.add(mode.name());
                }
                modes.add("off");
                return modes;
            }
            if ("pvp".equals(setting) || "keep-spawn-loaded".equals(setting)) {
                return Arrays.asList("true", "false", "UNCHANGED");
            }
        }
        if (args.length == 4 && "create".equals(args[0].toLowerCase(Locale.ENGLISH))) {
            return Collections.singletonList("0");
        }
        return Collections.emptyList();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        return this.getTabCompleteOptions(server, user.getSource(), commandLabel, args);
    }

    private boolean mayRun(final CommandSource sender, final String sub) {
        switch (sub) {
            case "create":
                return sender.isAuthorized("essence.world.create");
            case "delete":
                return sender.isAuthorized("essence.world.delete");
            case "load":
                return sender.isAuthorized("essence.world.load");
            case "unload":
                return sender.isAuthorized("essence.world.unload");
            case "settings":
                return sender.isAuthorized("essence.world.settings");
            case "tp":
                return !sender.isPlayer() || sender.isAuthorized("essence.world.others");
            default:
                return true;
        }
    }

    private List<String> worldNames(final Server server) {
        return server.getWorlds().stream().map(World::getName).collect(Collectors.toList());
    }
}
