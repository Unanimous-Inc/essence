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
import dev.essence.core.warps.WarpCategories;
import dev.essence.core.warps.WarpMenu;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Opens the warp category menu, lists the warps a player may use, edits a warp's category, icon and title, and
 * binds a sign to a warp.
 */
public class Commandwarps extends EssenceCommand {

    private static final String USE_NODE = "essence.warps";
    private static final String ADMIN_NODE = "essence.warps.admin";
    private static final List<String> ACTIONS = Arrays.asList(
            "browse", "list", "categories", "info", "category", "icon", "title", "sign", "reload");
    private static final List<String> ADMIN_ACTIONS = Arrays.asList(
            "category", "icon", "title", "sign", "reload");

    public Commandwarps() {
        super("warps");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        final Essence ess = (Essence) this.ess;
        requireAuth(sender, USE_NODE);
        if (args.length < 1) {
            final Player player = requirePlayer(sender, commandLabel);
            player.openInventory(WarpMenu.categories(ess, player, 0).getInventory());
            return;
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);

        if ("browse".equals(action)) {
            final Player player = requirePlayer(sender, commandLabel);
            player.openInventory(WarpMenu.categories(ess, player, 0).getInventory());
            return;
        }

        if ("list".equals(action)) {
            list(ess, sender, args.length > 1 ? args[1].toLowerCase(Locale.ENGLISH) : null);
            return;
        }

        if ("categories".equals(action)) {
            final Map<String, List<String>> visible = new WarpCategories(ess).visible(viewerOf(ess, sender));
            if (visible.isEmpty()) {
                sender.sendTl("warpsNone");
                return;
            }
            sender.sendTl("warpsCategories", String.join(", ", visible.keySet()));
            return;
        }

        if ("info".equals(action)) {
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final String warp = requireWarp(ess, args[1]);
            final User viewer = viewerOf(ess, sender);
            if (viewer != null && !WarpCategories.canUse(ess, viewer, warp)) {
                throw new TranslatableException("warpsMissing", warp);
            }
            final String icon = ess.getWarps().getIcon(warp);
            final String title = ess.getWarps().getTitle(warp);
            sender.sendTl("warpsInfoCategory", ess.getWarps().getCategory(warp));
            sender.sendTl("warpsInfoIcon", icon == null ? "-" : icon);
            sender.sendTl("warpsInfoTitle", title == null ? "-" : title);
            sender.sendTl("warpsInfoPermission", "essence.warps." + warp);
            return;
        }

        if ("category".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final String warp = requireWarp(ess, args[1]);
            final String category = args[2].toLowerCase(Locale.ENGLISH);
            if (!category.matches("[a-z0-9_-]{1,32}")) {
                throw new TranslatableException("warpsBadCategory", args[2]);
            }
            writeMeta(ess, warp, category, ess.getWarps().getIcon(warp), ess.getWarps().getTitle(warp));
            sender.sendTl("warpsCategorySet", warp, category);
            return;
        }

        if ("icon".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final String warp = requireWarp(ess, args[1]);
            final Material material = Material.matchMaterial(args[2].toUpperCase(Locale.ENGLISH));
            if (material == null || material == Material.AIR) {
                throw new TranslatableException("warpsBadIcon", args[2]);
            }
            writeMeta(ess, warp, ess.getWarps().getCategory(warp), material.name(), ess.getWarps().getTitle(warp));
            sender.sendTl("warpsIconSet", warp, material.name());
            return;
        }

        if ("title".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            }
            final String warp = requireWarp(ess, args[1]);
            final String title = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
            final String stored = "none".equalsIgnoreCase(title) || "-".equals(title) ? null : title;
            writeMeta(ess, warp, ess.getWarps().getCategory(warp), ess.getWarps().getIcon(warp), stored);
            if (stored == null) {
                sender.sendTl("warpsTitleCleared", warp);
            } else {
                sender.sendTl("warpsTitleSet", warp, stored);
            }
            return;
        }

        if ("sign".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            if (args.length < 2) {
                throw new NotEnoughArgumentsException();
            }
            final Player player = requirePlayer(sender, commandLabel);
            final String warp = requireWarp(ess, args[1]);
            final Block block = targetBlock(ess, player, args);
            final BlockState state = block.getState();
            if (!(state instanceof Sign)) {
                throw new TranslatableException("warpsSignNotSign");
            }
            final Sign sign = (Sign) state;
            sign.setLine(0, "[Warp]");
            sign.setLine(1, warp);
            sign.setLine(2, "");
            sign.setLine(3, "");
            sign.update(true);
            sender.sendTl("warpsSignBound", block.getX() + ", " + block.getY() + ", " + block.getZ(), warp);
            return;
        }

        if ("reload".equals(action)) {
            requireAuth(sender, ADMIN_NODE);
            ess.reload();
            sender.sendTl("warpsReloaded");
            return;
        }

        throw new NotEnoughArgumentsException();
    }

    private void list(final Essence ess, final CommandSource sender, final String category) throws Exception {
        final Map<String, List<String>> visible = new WarpCategories(ess).visible(viewerOf(ess, sender));
        if (category != null) {
            final List<String> names = visible.get(category);
            if (names == null || names.isEmpty()) {
                sender.sendTl("warpsNone");
                return;
            }
            sender.sendTl("warpsListCategory", category, String.join(", ", names));
            return;
        }
        if (visible.isEmpty()) {
            sender.sendTl("warpsNone");
            return;
        }
        for (final Map.Entry<String, List<String>> group : visible.entrySet()) {
            sender.sendTl("warpsListCategory", group.getKey(), String.join(", ", group.getValue()));
        }
    }

    private static void writeMeta(final Essence ess, final String warp, final String category, final String icon,
                                  final String title) throws TranslatableException {
        try {
            ess.getWarps().setWarpMeta(warp, category, icon, title);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("warpsWriteRefused", refused.getMessage());
        }
    }

    private static String requireWarp(final Essence ess, final String name) throws TranslatableException {
        if (!ess.getWarps().isWarp(name)) {
            throw new TranslatableException("warpsMissing", name);
        }
        return ess.getWarps().canonicalName(name);
    }

    private static Block targetBlock(final Essence ess, final Player player, final String[] args)
            throws TranslatableException {
        if (args.length >= 5) {
            final int x = coordinate(args[2]);
            final int y = coordinate(args[3]);
            final int z = coordinate(args[4]);
            return player.getWorld().getBlockAt(x, y, z);
        }
        final Block target = ess.getUser(player).getTargetBlock(6);
        if (target == null || target.getType() == Material.AIR) {
            throw new TranslatableException("warpsSignMissing");
        }
        return target;
    }

    private static int coordinate(final String raw) throws TranslatableException {
        try {
            return Integer.parseInt(raw);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("warpsSignBadCoords", raw);
        }
    }

    private static User viewerOf(final Essence ess, final CommandSource sender) {
        return sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null;
    }

    private void requireAuth(final CommandSource sender, final String node) throws TranslatableException {
        if (!sender.isAuthorized(node)) {
            throw new TranslatableException("noPerm", node);
        }
    }

    private Player requirePlayer(final CommandSource sender, final String commandLabel) throws TranslatableException {
        if (!sender.isPlayer()) {
            throw new TranslatableException("onlyPlayers", commandLabel);
        }
        return sender.getPlayer();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender,
                                                 final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final boolean admin = sender.isAuthorized(ADMIN_NODE);
            final List<String> options = new ArrayList<>();
            for (final String action : ACTIONS) {
                if (admin || !ADMIN_ACTIONS.contains(action)) {
                    options.add(action);
                }
            }
            return options;
        }
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        if (args.length == 2 && ("info".equals(action) || "category".equals(action) || "icon".equals(action)
                || "title".equals(action) || "sign".equals(action))) {
            final Essence ess = (Essence) this.ess;
            if (ess.getWarps() == null) {
                return new ArrayList<>();
            }
            if ("info".equals(action)) {
                final User viewer = viewerOf(ess, sender);
                final List<String> visible = new ArrayList<>();
                for (final String warp : ess.getWarps().getList()) {
                    if (viewer == null || WarpCategories.canUse(ess, viewer, warp)) {
                        visible.add(warp);
                    }
                }
                return visible;
            }
            if (!sender.isAuthorized(ADMIN_NODE)) {
                return new ArrayList<>();
            }
            return new ArrayList<>(ess.getWarps().getList());
        }
        if (args.length == 2 && "list".equals(action)) {
            final Essence ess = (Essence) this.ess;
            return new ArrayList<>(new WarpCategories(ess).visible(viewerOf(ess, sender)).keySet());
        }
        return new ArrayList<>();
    }
}
