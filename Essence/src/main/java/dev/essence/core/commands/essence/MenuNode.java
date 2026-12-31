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
package dev.essence.core.commands.essence;

import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.gui.GuiCommandRegistry;
import dev.essence.core.gui.MenuHolder;
import dev.essence.core.modules.CoreModule;
import org.bukkit.ChatColor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Opens the built-in menus with /essence menu. */
public final class MenuNode extends EssenceTreeNode {

    @Override
    public String usageArguments() {
        return "[homes|warps|kits|teleport|economy|moderation|info|reload]";
    }

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.gui.use");
    }

    private static final List<String> TYPES = Arrays.asList(
            "homes", "warps", "kits", "teleport", "economy", "moderation", "info",
            "players", "search", "commands", "warnings");

    public MenuNode() {
        super("menu", "gui");
    }

    @Override
    protected boolean isAvailable() {
        // A tree built without a plugin behind it (the node-tree tests) has nothing to consult and stays offerable.
        if (!(this.ess instanceof Essence)) {
            return true;
        }
        return ((Essence) this.ess).getModules().isEnabled(CoreModule.GUI);
    }

    @Override
    protected void run(final User user, final String commandLabel, final String[] args) {
        if (!isAvailable()) {
            user.sendTl("commandDisabled", commandLabel);
            return;
        }
        if (!user.getSource().isPlayer()) {
            user.sendTl("onlyPlayers", commandLabel);
            return;
        }
        if (!user.isAuthorized("essence.gui.use")) {
            user.sendMessage(ChatColor.RED + "You do not have permission to use the Essence menus.");
            return;
        }
        // One screen name is read; everything after it used to be dropped without a word, so a person who typed
        // more saw the first screen open and no hint that the rest of the line went nowhere.
        if (args.length > 1) {
            user.sendTl("menuOnlyOneScreenName", args[1], commandLabel, args[0]);
            return;
        }
        final Essence plugin = (Essence) ess;
        if (args.length > 0 && "reload".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.gui.reload")) {
                user.sendMessage(ChatColor.RED + "You do not have permission to reload the Essence menus.");
                return;
            }
            plugin.getGuiConfig().reloadConfig();
            plugin.getMenus().reload();
            user.sendMessage(ChatColor.GREEN + "Essence menu configuration reloaded.");
            return;
        }
        if (args.length == 0) {
            plugin.getMenus().openMain(user.getBase());
            return;
        }
        final String name = args[0].toLowerCase(Locale.ROOT);
        if ("configs".equals(name)) {
            if (!user.isAuthorized("essence.reload")) {
                user.sendMessage(ChatColor.RED + "You do not have permission to reload the Essence configuration.");
                return;
            }
            plugin.getMenus().open(user.getBase(), MenuHolder.Type.CONFIG, 0);
            return;
        }
        for (final String type : TYPES) {
            if (type.equals(name)) {
                if ("commands".equals(name)) {
                    plugin.getMenus().open(user.getBase(), MenuHolder.Type.CATEGORIES, 0);
                } else if ("economy".equals(name)) {
                    plugin.getMenus().openEconomy(user.getBase(), MenuHolder.Type.MAIN);
                } else if ("info".equals(name) || "players".equals(name)) {
                    plugin.getMenus().openPlayers(user.getBase(), "info", MenuHolder.Type.MAIN);
                } else if ("search".equals(name)) {
                    plugin.getMenus().openSearch(user.getBase(), "info", MenuHolder.Type.MAIN);
                } else {
                    plugin.getMenus().open(user.getBase(), MenuHolder.Type.valueOf(type.toUpperCase(Locale.ROOT)), 0);
                }
                return;
            }
        }
        if ("staff".equals(name) && plugin.getModules().isEnabled(CoreModule.ANTICHEAT)) {
            if (!user.isAuthorized("essence.anticheat.staff")) {
                user.sendTl("noPerm", "essence.anticheat.staff");
                return;
            }
            plugin.getAnticheat().openStaff(user.getBase(), 0);
            return;
        }
        if (GuiCommandRegistry.isCategory(name)) {
            plugin.getMenus().openCategory(user.getBase(), name);
            return;
        }
        // A screen name this node does not know used to open the top-level menu, so a typo read as the screen
        // the player meant being empty. Name the argument that was not understood, and the screens that exist.
        user.sendMessage(ChatColor.RED + "There is no screen called '" + args[0] + "'. Try one of: "
                + knownScreens() + ".");
    }

    /** Every screen name this node opens, in the order the tab completer offers them. */
    private String knownScreens() {
        final List<String> names = new ArrayList<>(TYPES);
        if (this.ess instanceof Essence
                && ((Essence) this.ess).getModules().isEnabled(CoreModule.ANTICHEAT)) {
            names.add("staff");
        }
        names.addAll(GuiCommandRegistry.CATEGORIES);
        return String.join(", ", names);
    }

    @Override
    protected List<String> tabComplete(final User user, final String commandLabel, final String[] args) {
        if (!isAvailable()) {
            return Collections.emptyList();
        }
        final List<String> completions = new ArrayList<>(TYPES);
        if (this.ess instanceof Essence
                && ((Essence) this.ess).getModules().isEnabled(CoreModule.ANTICHEAT)
                && user.isAuthorized("essence.anticheat.staff")) {
            completions.add("staff");
        }
        completions.addAll(GuiCommandRegistry.CATEGORIES);
        if (user.isAuthorized("essence.reload")) {
            completions.add("configs");
        }
        if (user.isAuthorized("essence.gui.reload")) {
            completions.add("reload");
        }
        return completions;
    }
}
