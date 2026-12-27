package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.Warps;
import dev.essence.core.api.IWarps;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.IUser;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

public class Commandwarp extends EssenceCommand {
    private static final int WARPS_PER_PAGE = 20;

    public Commandwarp() {
        super("warp");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0 || args[0].matches("[0-9]+")) {
            if (!user.isAuthorized("essence.warp.list")) {
                throw new TranslatableException("warpListPermission");
            }
            warpList(user.getSource(), args, user);
            throw new NoChargeException();
        }

        //TODO: Remove 'otherplayers' permission.
        if (args.length == 2 && (user.isAuthorized("essence.warp.otherplayers") || user.isAuthorized("essence.warp.others"))) {
            final User otherUser = getPlayer(server, user, args, 1);
            warpUser(user, otherUser, args[0], commandLabel);
            throw new NoChargeException();
        }
        if (args.length == 2) {
            // A named player is not the sender's to move. Falling through warped the sender to the warp and left the
            // player they named standing, so the moderator was sent instead of the person the command was about.
            throw new TranslatableException("noPerm", "essence.warp.others");
        }
        warpUser(user, user, args[0], commandLabel);
        throw new NoChargeException();
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2 || NumberUtil.isInt(args[0])) {
            warpList(sender, args, null);
            throw new NoChargeException();
        }
        final User otherUser = getPlayer(server, args, 1, true, false);
        final CompletableFuture<Boolean> future = getNewTeleportFuture(otherUser, sender, commandLabel);
        future.thenAccept(success -> {
            if (!success) {
                // The future tells the teleportee; the console operator who typed the command reads the log and was
                // left with no line to tell a refused move from one that worked.
                this.sendOnPrimaryThread(() -> sender.sendTl("teleportRefused"));
            }
        });
        otherUser.getAsyncTeleport().warp(otherUser, args[0], null, TeleportCause.COMMAND, future);
        throw new NoChargeException();
    }

    //TODO: Use one of the new text classes, like /help ?
    private void warpList(final CommandSource sender, final String[] args, final IUser user) throws Exception {
        final IWarps warps = ess.getWarps();
        final List<String> warpNameList = getAvailableWarpsFor(user);

        if (warpNameList.isEmpty()) {
            throw new TranslatableException("noWarpsDefined");
        }
        int page = 1;
        if (args.length > 0 && NumberUtil.isInt(args[0])) {
            page = Integer.parseInt(args[0]);
        }

        final int maxPages = (int) Math.ceil(warpNameList.size() / (double) WARPS_PER_PAGE);

        if (page < 1) {
            page = 1;
        }
        if (page > maxPages) {
            page = maxPages;
        }

        final int warpPage = (page - 1) * WARPS_PER_PAGE;
        final String warpList = StringUtil.joinList(warpNameList.subList(warpPage, warpPage + Math.min(warpNameList.size() - warpPage, WARPS_PER_PAGE)));

        if (warpNameList.size() > WARPS_PER_PAGE) {
            sender.sendTl("warpsCount", warpNameList.size(), page, maxPages);
            sender.sendTl("warpList", warpList);
        } else {
            sender.sendTl("warps", warpList);
        }
    }

    private void warpUser(final User owner, final User user, final String typedName, final String commandLabel) throws Exception {
        // Store lookups ignore case, but the per-warp node and the warp's trade name are spelled the way /warp lists
        // the warp: resolving once here authorizes what an operator was shown for a name typed in another case, and
        // turns a name no warp answers to into the missing warp it is instead of a node nobody could hold.
        if (!ess.getWarps().isWarp(typedName)) {
            throw new WarpNotFoundException();
        }
        final String name = ess.getWarps().canonicalName(typedName);
        final Trade chargeWarp = new Trade("warp-" + name.toLowerCase(Locale.ENGLISH).replace('_', '-'), ess);
        final Trade chargeCmd = new Trade(this.getName(), ess);
        final BigDecimal fullCharge = chargeWarp.getCommandCost(user).add(chargeCmd.getCommandCost(user));
        final Trade charge = new Trade(fullCharge, ess);
        charge.isAffordableFor(owner);
        final String statedPermission = ((Warps) ess.getWarps()).getWarpPermission(name);
        if (!statedPermission.isEmpty()) {
            if (!owner.isAuthorized(statedPermission)) {
                throw new TranslatableException("warpUsePermission");
            }
        } else if (ess.getSettings().getPerWarpPermission() && !owner.isAuthorized("essence.warps." + name)) {
            throw new TranslatableException("warpUsePermission");
        }
        final CompletableFuture<Boolean> future = getNewTeleportFuture(user, owner.getSource(), commandLabel);
        future.thenAccept(success -> {
            if (!success && !owner.equals(user)) {
                // The traveller reads teleportRefused from the future; the operator who typed the command has no
                // other signal that the player stayed where they were.
                this.sendOnPrimaryThread(() -> owner.sendTl("teleportRefused"));
            }
        });
        owner.getAsyncTeleport().warp(user, name, charge, TeleportCause.COMMAND, future);
        MetricsAccess.increment(ess, MetricsCatalog.KEY_WARPS_USED);
        MetricsAccess.increment(ess, MetricsCatalog.TELEPORT_PREFIX + "warp");
    }

    private boolean warpAllowed(final IUser user, final String warpName) {
        final String stated = ((Warps) ess.getWarps()).getWarpPermission(warpName);
        if (!stated.isEmpty()) {
            return user != null && user.isAuthorized(stated);
        }
        return !ess.getSettings().getPerWarpPermission() || (user != null
                && user.isAuthorized("essence.warps." + warpName));
    }

    private List<String> getAvailableWarpsFor(final IUser user) {
        if (user != null) {
            return ess.getWarps().getList().stream()
                .filter(warpName -> warpAllowed(user, warpName))
                .collect(Collectors.toList());
        }

        return new ArrayList<>(ess.getWarps().getList());
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1 && user.isAuthorized("essence.warp.list")) {
            return getAvailableWarpsFor(user);
        } else if (args.length == 2 && (user.isAuthorized("essence.warp.otherplayers") || user.isAuthorized("essence.warp.others"))) {
            //TODO: Remove 'otherplayers' permission.
            return getPlayers(user);
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return new ArrayList<>(ess.getWarps().getList());
        } else if (args.length == 2) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
