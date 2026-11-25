package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.core.api.IWarps;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.events.WarpModifyEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;

public class Commandsetwarp extends EssentialsCommand {
    public Commandsetwarp() {
        super("setwarp");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        if (NumberUtil.isInt(args[0]) || args[0].isEmpty()) {
            throw new TranslatableException("invalidWarpName");
        }

        if (StringUtil.isReservedFileName(args[0])) {
            throw new TranslatableException("invalidWarpName");
        }

        final IWarps warps = ess.getWarps();
        Location warpLoc = null;

        try {
            warpLoc = warps.getWarp(args[0]);
        } catch (final WarpNotFoundException ignored) {
        }
        if (warpLoc == null) {
            final WarpModifyEvent event = new WarpModifyEvent(user, args[0], null, user.getLocation(), WarpModifyEvent.WarpModifyCause.CREATE);
            Bukkit.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return;
            }
            warps.setWarp(user, args[0], user.getLocation());
        } else if (user.isAuthorized("essentials.warp.overwrite." + StringUtil.safeString(args[0]))) {
            final WarpModifyEvent event = new WarpModifyEvent(user, args[0], warpLoc, user.getLocation(), WarpModifyEvent.WarpModifyCause.UPDATE);
            Bukkit.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return;
            }
            warps.setWarp(user, args[0], user.getLocation());
        } else {
            throw new TranslatableException("warpOverwrite");
        }
        user.sendTl("warpSet", args[0]);
    }
}
