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
import dev.essence.core.I18n;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureFacet;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.api.ISettings;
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
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    private static final String TARGET_PLACEHOLDER = "%ESSENCE_TARGET%";
    private static final int DEFAULT_MAX_DISPATCHES = 100;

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
        // The buffer is the whole line being typed, arguments and all, so the command is its first word.
        final String label = getLabel(buffer.trim().split("\\s+")[0]);
        if (label.isEmpty() || !isSelectorCommand(label) || !event.getSender().hasPermission(PERM_USE)) {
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
     * @return true when the line was handled here and the original should be cancelled:
     *     either because it was expanded or because the sender may not use it
     */
    private boolean handle(final CommandSender sender, final String message) {
        final String[] args = message.trim().split("\\s+");
        if (args.length == 0) {
            return false;
        }
        final String label = getLabel(args[0]);
        if (label.isEmpty() || !isSelectorCommand(label)) {
            return false;
        }

        final List<Integer> indexes = new ArrayList<>();
        final List<String> selectors = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            final String token = args[i];
            if (!token.startsWith("@")) {
                continue;
            }
            final String kind = getKind(token);
            if (kind == null) {
                // Not one of @a/@p/@r/@s, so it is not ours to expand.
                continue;
            }
            // Plain @p/@s are already resolved natively by Essence for players.
            // Only expand them here for console/command blocks or when filtered.
            if (("p".equals(kind) || "s".equals(kind)) && sender instanceof Player
                    && token.indexOf('[') == -1) {
                continue;
            }
            // A selector this sender may not expand is refused here rather than left in
            // the line: the command would take "@a" for a player name and answer
            // "player not found" instead of naming the permission that is missing.
            final String missing = missingPermission(sender, kind);
            if (missing != null) {
                reportNoPerm(sender, missing);
                return true;
            }
            // A selector split across two tokens (spaces inside brackets) is not a
            // valid Minecraft selector. Refuse it instead of forwarding the tail as
            // a command argument.
            if (token.indexOf('[') >= 0 && token.indexOf(']') < 0) {
                sender.sendMessage("§cEssence: invalid target selector.");
                return true;
            }
            if (VersionUtil.PRE_FLATTENING && token.indexOf('[') >= 0) {
                sender.sendMessage("§cEssence: selector filters require Minecraft 1.13 or newer.");
                return true;
            }
            indexes.add(i);
            selectors.add(token);
        }
        if (indexes.isEmpty()) {
            return false;
        }
        if (!sender.hasPermission(PERM_USE)) {
            // The node the completions are gated on gates the expansion too: offering the heads to a sender who may
            // not expand one is decoration, and refusing here cancels a line that would otherwise run with "@a" read
            // as a player name. A line with no selector never reaches this point, so nothing else is affected.
            reportNoPerm(sender, PERM_USE);
            return true;
        }

        final List<List<String>> groups = new ArrayList<>();
        for (final String selector : selectors) {
            final List<Player> targets = resolve(sender, selector, getKind(selector));
            if (targets.isEmpty()) {
                sender.sendMessage("§cEssence: no player matched " + selector + ".");
                return true;
            }
            final List<String> names = new ArrayList<>(targets.size());
            for (final Player target : targets) {
                names.add(target.getName());
            }
            groups.add(names);
            MetricsAccess.increment(this.essence, MetricsCatalog.SELECTOR_PREFIX + getKind(selector));
        }

        // No per-command multi-target gate: a selector may stand in for a player name in
        // any command this listener handles, so whoever can run the command can run it
        // against everyone the selector matches. The command's own permission still applies.
        final long total = countCombinations(groups);
        final int max = maxDispatches();
        if (total > max) {
            sender.sendMessage("§cEssence: that would run the command " + total + " times; the limit is " + max + ".");
            return true;
        }

        final String template = buildTemplate(args, indexes);
        int applied = 0;
        for (final List<String> combination : combine(groups)) {
            // A line another plugin cancels never reaches its command, so it is not one of the ones applied.
            if (dispatch(sender, applyTargets(template, combination))) {
                applied++;
            }
        }
        if (applied == 0) {
            // Every rewritten line was cancelled, so the command did nothing: silence here is indistinguishable
            // from the selector having worked, and the sender is left believing it ran.
            sender.sendMessage("§cEssence: every one of the " + total + " commands was cancelled, so nothing ran.");
        } else if (applied > 1) {
            sender.sendMessage(selectors.size() > 1
                    ? "§aEssence: command applied " + applied + " times."
                    : "§aEssence: command applied to " + applied + " players.");
        }
        return true;
    }

    /** The command line with every selector token replaced by a placeholder. */
    static String buildTemplate(final String[] args, final List<Integer> selectorIndexes) {
        final StringBuilder template = new StringBuilder();
        for (int i = 0; i < args.length; i++) {
            if (selectorIndexes.contains(i)) {
                template.append(TARGET_PLACEHOLDER);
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

    static String buildTemplate(final String[] args, final int selectorIndex) {
        return buildTemplate(args, Collections.singletonList(selectorIndex));
    }

    /** Fill the placeholders left by buildTemplate, one per selector, in order. */
    static String applyTargets(final String template, final List<String> names) {
        // One left-to-right pass, so text that a name happens to contain is never
        // looked at again by a later substitution.
        final Matcher matcher = Pattern.compile(Pattern.quote(TARGET_PLACEHOLDER)).matcher(template);
        final StringBuffer buffer = new StringBuffer();
        int index = 0;
        while (matcher.find()) {
            final String name = index < names.size() ? names.get(index) : matcher.group();
            matcher.appendReplacement(buffer, Matcher.quoteReplacement(name));
            index++;
        }
        matcher.appendTail(buffer);
        return buffer.toString();
    }

    /** Every combination that takes one name from each group, in order. */
    static List<List<String>> combine(final List<List<String>> groups) {
        List<List<String>> result = new ArrayList<>();
        result.add(Collections.<String>emptyList());
        for (final List<String> group : groups) {
            final List<List<String>> next = new ArrayList<>(result.size() * group.size());
            for (final List<String> prefix : result) {
                for (final String name : group) {
                    final List<String> combination = new ArrayList<>(prefix.size() + 1);
                    combination.addAll(prefix);
                    combination.add(name);
                    next.add(combination);
                }
            }
            result = next;
        }
        return result;
    }

    static long countCombinations(final List<List<String>> groups) {
        long total = 1;
        for (final List<String> group : groups) {
            total *= group.size();
        }
        return total;
    }

    /**
     * Emit the preprocess event before dispatch so other plugins still see the real command.
     *
     * @param sender who the rewritten line runs as
     * @param command the rewritten line, without its leading slash
     * @return true when the line reached the dispatcher, false when another plugin cancelled it
     */
    private static boolean dispatch(final CommandSender sender, final String command) {
        if (sender instanceof Player) {
            final PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent((Player) sender, "/" + command);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return false;
            }
        } else {
            final ServerCommandEvent event = new ServerCommandEvent(sender, command);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return false;
            }
        }
        Bukkit.dispatchCommand(sender, command);
        return true;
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

    /**
     * The node that stops this sender expanding the selector head, or null when none does.
     * The head's own node is named before the feature gate, because granting it is what an
     * admin reaches for and a sender without it is the common case.
     */
    private static String missingPermission(final CommandSender sender, final String kind) {
        final String node = permissionNode(kind);
        if (node != null && !sender.hasPermission(node)) {
            return node;
        }
        return sender.hasPermission(PERM_USE) ? null : PERM_USE;
    }

    private static String permissionNode(final String kind) {
        switch (kind) {
            case "a":
                return PERM_ALL;
            case "r":
                return PERM_RANDOM;
            case "p":
                return PERM_CLOSEST;
            case "s":
                return PERM_SELF;
            default:
                return null;
        }
    }

    /** Reuse the stock noPerm wording, so a denied selector reads like every other denial. */
    private static void reportNoPerm(final CommandSender sender, final String node) {
        final AdventureFacet facet = AdventureUtil.getAdventureFacet();
        final String translation = I18n.tlLiteral("noPerm", node);
        if (facet != null && !translation.isEmpty()) {
            sender.sendMessage(facet.miniToLegacy(translation));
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

    /** Essence commands, plus any other plugin's command the config opts in, minus the deny list. */
    private boolean isSelectorCommand(final String label) {
        final Settings settings = settings();
        final String plain = stripNamespace(label);
        if (settings != null && settings.getSelectorDenyList().contains(plain)) {
            return false;
        }
        if (isEssenceCommand(label)) {
            return true;
        }
        return settings != null && settings.getSelectorOtherPlugins().contains(plain);
    }

    private static String stripNamespace(final String label) {
        final int colon = label.indexOf(':');
        return colon < 0 ? label : label.substring(colon + 1);
    }

    private int maxDispatches() {
        final Settings settings = settings();
        return settings == null ? DEFAULT_MAX_DISPATCHES : settings.getSelectorMaxDispatches();
    }

    private Settings settings() {
        if (essence == null) {
            return null;
        }
        final ISettings current = essence.getSettings();
        return current instanceof Settings ? (Settings) current : null;
    }
}
