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

import java.util.logging.Level;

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

        // Existence is the store's answer and never depends on the world being loaded: getWarp resolves the recorded
        // location, so a warp set up for a world that is not currently loaded reads as a warp that does not exist,
        // and asking it here sent the overwrite of that warp down the create path without the overwrite node.
        if (!warps.isWarp(name)) {
            final WarpModifyEvent event = new WarpModifyEvent(user, name, null, user.getLocation(), WarpModifyEvent.WarpModifyCause.CREATE);
            Bukkit.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                user.sendTl("cancelledByAPlugin");
                return;
            }
            store(user, warps, name);
        } else if (user.isAuthorized("essence.warp.overwrite." + warps.canonicalName(name))) {
            // The node is spelled the way the store holds the warp, which is what /warp lists and an operator grants:
            // a warp stored as 'market' answers to essence.warp.overwrite.market even when the sender typed 'MARKET'.
            final WarpModifyEvent event = new WarpModifyEvent(user, name, previousLocation(warps, name), user.getLocation(), WarpModifyEvent.WarpModifyCause.UPDATE);
            Bukkit.getServer().getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                user.sendTl("cancelledByAPlugin");
                return;
            }
            store(user, warps, name);
        } else {
            throw new TranslatableException("warpOverwrite");
        }
        user.sendTl("warpSet", name);
    }

    /**
     * Hands the warp to the store and turns a write the disk refused into the refusal it is.
     *
     * <p>{@code Warps#setWarp} used to queue the file write and serve the warp anyway, so `/setwarp` answered
     * "Warp set" for a warp the next start did not have, or for the old location it was meant to replace.</p>
     *
     * @param user the sender, recorded as the warp's last owner
     * @param warps the store
     * @param name the warp being created or moved
     * @throws TranslatableException when the warp file could not be written
     * @throws Exception when the warp store refused the name, which it reports itself
     */
    private void store(final User user, final IWarps warps, final String name) throws Exception {
        try {
            warps.setWarp(user, name, user.getLocation());
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, "Could not write warp '" + name + "' to its file, so it was not set: "
                    + refused.getMessage(), refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
    }

    /**
     * The location an existing warp is being moved away from, for the event the update fires.
     *
     * @param warps the warp store
     * @param name the warp name
     * @return the stored location, or {@code null} when the world it is recorded in is not loaded
     */
    private static Location previousLocation(final IWarps warps, final String name) {
        try {
            return warps.getWarp(name);
        } catch (final WarpNotFoundException worldNotLoaded) {
            return null;
        }
    }
}
