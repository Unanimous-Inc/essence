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

public class Commandsetwarp extends EssenceCommand {
    public Commandsetwarp() {
        this("setwarp");
    }

    protected Commandsetwarp(final String name) {
        super(name);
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

        setWarp(user, args[0]);
    }

    /**
     * Creates or updates the named warp at the user's location, firing {@link WarpModifyEvent}
     * and honouring the per-warp overwrite permission.
     *
     * @param user the user whose location becomes the warp
     * @param name the warp name
     */
    protected void setWarp(final User user, final String name) throws Exception {
        final IWarps warps = ess.getWarps();
        Location warpLoc = null;

        try {
            warpLoc = warps.getWarp(name);
        } catch (final WarpNotFoundException ignored) {
        }
        if (warpLoc == null) {
            final WarpModifyEvent event = new WarpModifyEvent(user, name, null, user.getLocation(), WarpModifyEvent.WarpModifyCause.CREATE);
            Bukkit.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return;
            }
            warps.setWarp(user, name, user.getLocation());
        } else if (user.isAuthorized("essence.warp.overwrite." + warps.canonicalName(name))) {
            // The node is spelled the way the store holds the warp, which is what /warp lists and an operator grants:
            // a warp stored as 'market' answers to essence.warp.overwrite.market even when the sender typed 'MARKET'.
            final WarpModifyEvent event = new WarpModifyEvent(user, name, warpLoc, user.getLocation(), WarpModifyEvent.WarpModifyCause.UPDATE);
            Bukkit.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                return;
            }
            warps.setWarp(user, name, user.getLocation());
        } else {
            throw new TranslatableException("warpOverwrite");
        }
        user.sendTl("warpSet", name);
    }
}
