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
package dev.essence.core.selectors;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.server.TabCompleteEvent;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Adds vanilla-style player target selectors to Essence commands.
 *
 * <p>This is an original implementation. It deliberately does not reuse code
 * from any third-party selector addon; see NOTICE for attribution of the idea.</p>
 */
public final class NativeSelectors implements Listener {

    private static final String PERM_USE = "essence.selectors.use";
    private static final String PERM_ALL = "essence.selectors.all";
    private static final String PERM_RANDOM = "essence.selectors.random";
    private static final String PERM_CLOSEST = "essence.selectors.closest";
    private static final String PERM_SELF = "essence.selectors.self";
    private static final Random RANDOM = new Random();

    private final Essence essence;

    public NativeSelectors(final Essence essence) {
        this.essence = essence;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerCommand(final PlayerCommandPreprocessEvent event) {
        if (handle(event.getPlayer(), event.getMessage())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onServerCommand(final ServerCommandEvent event) {
        if (handle(event.getSender(), event.getCommand())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onTabComplete(final TabCompleteEvent event) {
        final String buffer = event.getBuffer();
        final String label = getLabel(buffer);
        if (label.isEmpty() || !isEssenceCommand(label) || !event.getSender().hasPermission(PERM_USE)) {
            return;
        }
        final List<String> completions = new ArrayList<>(event.getCompletions());
        boolean changed = false;
        // Only advertise selectors when the user is actually typing one. This
        // avoids clobbering Bukkit's own completions (upstream issue #6242).
        boolean typingSelector = false;
        for (final String word : buffer.split("\\s+")) {
            if (word.startsWith("@")) {
                typingSelector = true;
                break;
            }
        }
        if (typingSelector) {
            changed |= completions.remove("*");
            changed |= completions.remove("**");
            if (event.getSender().hasPermission(PERM_ALL)) {
                changed |= completions.add("@a");
                changed |= completions.add("@a[");
            }
            if (event.getSender().hasPermission(PERM_RANDOM)) {
                changed |= completions.add("@r");
                changed |= completions.add("@r[");
            }
            if (event.getSender().hasPermission(PERM_CLOSEST)) {
                changed |= completions.add("@p");
                changed |= completions.add("@p[");
            }
            if (event.getSender().hasPermission(PERM_SELF)) {
                changed |= completions.add("@s");
                changed |= completions.add("@s[");
            }
        }
        if (changed) {
            event.setCompletions(completions);
        }
    }

    /**
     * @return true when the command was expanded and the original should be cancelled
     */
    private boolean handle(final CommandSender sender, final String message) {
        final String[] args = message.trim().split("\\s+");
        if (args.length == 0) {
            return false;
        }
        final String label = getLabel(args[0]);
        if (label.isEmpty() || !isEssenceCommand(label) || !sender.hasPermission(PERM_USE)) {
            return false;
        }

        int selectorIndex = -1;
        for (int i = 1; i < args.length; i++) {
            if (args[i].startsWith("@")) {
                selectorIndex = i;
                break;
            }
        }
        if (selectorIndex == -1) {
            return false;
        }

        final String selector = args[selectorIndex];
        final String kind = getKind(selector);
        if (kind == null || !hasPermission(sender, kind)) {
            return false;
        }
        // A selector split across two tokens (spaces inside brackets) is not a
        // valid Minecraft selector. Refuse it instead of forwarding the tail as
        // a command argument.
        if (selector.indexOf('[') >= 0 && selector.indexOf(']') < 0) {
            sender.sendMessage("§cEssence: invalid target selector.");
            return true;
        }
        if (VersionUtil.PRE_FLATTENING && selector.indexOf('[') >= 0) {
            sender.sendMessage("§cEssence: selector filters require Minecraft 1.13 or newer.");
            return true;
        }
        // Plain @p/@s are already resolved natively by Essence for players.
        // Only expand them here for console/command blocks or when filtered.
        if (("p".equals(kind) || "s".equals(kind)) && sender instanceof Player
                && selector.indexOf('[') == -1) {
            return false;
        }

        final List<Player> targets = resolve(sender, selector, kind);
        if (targets.isEmpty()) {
            sender.sendMessage("§cEssence: no player matched " + selector + ".");
            return true;
        }
        // @a/@r must never silently bypass a command's explicit multi-target
        // permission, for example essence.msg.multiple or essence.sudo.multiple.
        if (targets.size() > 1 && sender instanceof Player) {
            final PluginCommand command = Bukkit.getPluginCommand(label);
            final String name = command == null ? label : command.getName();
            if (!sender.hasPermission("essence." + name.toLowerCase(Locale.ROOT) + ".multiple")) {
                sender.sendMessage("§cEssence: you are not allowed to target multiple players with " + name + ".");
                return true;
            }
        }

        final String template = buildTemplate(args, selectorIndex);
        for (final Player target : targets) {
            dispatch(sender, template.replace("%ESSENCE_TARGET%", target.getName()));
        }
        if (targets.size() > 1) {
            sender.sendMessage("§aEssence: command applied to " + targets.size() + " players.");
        }
        return true;
    }

    /** The command line with the selector token replaced by a placeholder. */
    static String buildTemplate(final String[] args, final int selectorIndex) {
        final StringBuilder template = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            if (i == selectorIndex) {
                template.append("%ESSENCE_TARGET%");
            } else if (i == 0) {
                // The rewritten line goes to Bukkit.dispatchCommand, which resolves args[0]
                // against the command map. No label there carries a leading slash, but a
                // player-typed message does, so it has to go or the dispatch finds nothing.
                template.append(args[0].startsWith("/") ? args[0].substring(1) : args[0]);
            } else {
                template.append(args[i]);
            }
            if (i < args.length - 1) {
                template.append(' ');
            }
        }
        return template.toString();
    }

    /** Emit the preprocess event before dispatch so other plugins still see the real command. */
    private static void dispatch(final CommandSender sender, final String command) {
        if (sender instanceof Player) {
            final PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent((Player) sender, "/" + command);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return;
            }
        } else {
            final ServerCommandEvent event = new ServerCommandEvent(sender, command);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return;
            }
        }
        Bukkit.dispatchCommand(sender, command);
    }

    private List<Player> resolve(final CommandSender sender, final String selector, final String kind) {
        final Set<Player> players = new LinkedHashSet<>();
        if (VersionUtil.PRE_FLATTENING) {
            // Bukkit.selectEntities does not exist on 1.8.8-1.12.2. Filters are
            // rejected in handle(); the four basic selectors still work.
            if ("a".equals(kind)) {
                for (final Player player : Bukkit.getOnlinePlayers()) {
                    if (isVisible(player, sender)) {
                        players.add(player);
                    }
                }
            } else if ("r".equals(kind)) {
                final List<Player> online = new ArrayList<>();
                for (final Player player : Bukkit.getOnlinePlayers()) {
                    if (isVisible(player, sender)) {
                        online.add(player);
                    }
                }
                if (!online.isEmpty()) {
                    players.add(online.get(RANDOM.nextInt(online.size())));
                }
            } else if (sender instanceof Player && isVisible((Player) sender, sender)) {
                players.add((Player) sender);
            }
            return new ArrayList<>(players);
        }
        try {
            final List<Entity> entities = Bukkit.selectEntities(sender, selector);
            for (final Entity entity : entities) {
                if (entity instanceof Player && isVisible((Player) entity, sender)) {
                    players.add((Player) entity);
                }
            }
        } catch (final IllegalArgumentException ex) {
            sender.sendMessage("§cEssence: " + ex.getMessage());
        } catch (final LinkageError ex) {
            // Extremely old or patched server without the selector API.
            sender.sendMessage("§cEssence: target selectors are not available on this server version.");
        }
        return new ArrayList<>(players);
    }

    /** Never let a selector enumerate vanished players or players hidden from the sender. */
    private boolean isVisible(final Player target, final CommandSender sender) {
        if (essence == null) {
            return true;
        }
        final User user = essence.getUser(target);
        if (user == null || user.isHidden()) {
            return false;
        }
        return !(sender instanceof Player) || !user.isHiddenFrom((Player) sender);
    }

    private static boolean hasPermission(final CommandSender sender, final String kind) {
        switch (kind) {
            case "a":
                return sender.hasPermission(PERM_ALL);
            case "r":
                return sender.hasPermission(PERM_RANDOM);
            case "p":
                return sender.hasPermission(PERM_CLOSEST);
            case "s":
                return sender.hasPermission(PERM_SELF);
            default:
                return false;
        }
    }

    static String getKind(final String selector) {
        if (selector.length() < 2 || selector.charAt(0) != '@') {
            return null;
        }
        final char c = Character.toLowerCase(selector.charAt(1));
        if (c == 'a' || c == 'r' || c == 'p' || c == 's') {
            return String.valueOf(c);
        }
        return null;
    }

    static String getLabel(final String token) {
        final String label = token.startsWith("/") ? token.substring(1) : token;
        return label.toLowerCase(Locale.ROOT);
    }

    private static boolean isEssenceCommand(final String label) {
        final PluginCommand command = Bukkit.getPluginCommand(label);
        return command != null && command.getPlugin() != null
                && command.getPlugin().getName().startsWith("Essence");
    }
}
