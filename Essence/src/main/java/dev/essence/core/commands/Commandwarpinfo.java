package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.warps.WarpCategories;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Location;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Commandwarpinfo extends EssenceCommand {

    public Commandwarpinfo() {
        super("warpinfo");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }
        final String name = args[0];
        if (!ess.getWarps().isWarp(name)) {
            throw new TranslatableException("warpNotExist");
        }
        if (sender.isPlayer()) {
            final Essence plugin = (Essence) this.ess;
            final User user = plugin.getUser(sender.getPlayer());
            if (user == null || !WarpCategories.canUse(plugin, user, ess.getWarps().canonicalName(name))) {
                throw new TranslatableException("warpNotExist");
            }
        }
        final Location loc;
        try {
            loc = ess.getWarps().getWarp(name);
        } catch (final WarpNotFoundException worldNotLoaded) {
            // Existence was settled by isWarp above, so the store refusing the location is about the world the
            // warp is recorded in, not about the warp. An operator sent looking for a missing warp has nothing
            // to fix: the warp is there and only its world is not.
            final String world = ess.getWarps().getWarpWorld(name);
            throw new TranslatableException("worldNotLoaded", world == null || world.isEmpty() ? name : world);
        }
        sender.sendTl("warpInfo", name);
        sender.sendTl("whoisLocation", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            if (sender.isPlayer()) {
                final Essence plugin = (Essence) this.ess;
                final User user = plugin.getUser(sender.getPlayer());
                final List<String> list = new ArrayList<>();
                for (String curWarp : ess.getWarps().getList()) {
                    if (WarpCategories.canUse(plugin, user, curWarp)) {
                        list.add(curWarp);
                    }
                }
                return list;
            }
            return new ArrayList<>(ess.getWarps().getList());
        } else {
            return Collections.emptyList();
        }
    }
}
