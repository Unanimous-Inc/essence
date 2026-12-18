package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.util.concurrent.CompletableFuture;

public class SignWarp extends EssenceSign {
    public SignWarp() {
        super("Warp");
    }

    @Override
    protected boolean onSignCreate(final ISign sign, final User player, final String username, final IEssence ess) throws SignException {
        validateTrade(sign, 3, ess);
        final String warpName = sign.getLine(1);

        if (warpName.isEmpty()) {
            sign.setLine(1, "§c<Warp name>");
            throw new SignException("invalidSignLine", 1);
        }
        // A warp file records its world by name, so the store resolves that world only when it is asked for the
        // location: a warp in a world this server has not loaded answers a location lookup with "no such warp", and a
        // creation check that probed getWarp told the player a warp that plainly exists was gone. Existence is
        // isWarp's answer, the same one the interact path below decides with, and which world it points at is the
        // store's business rather than the sign's.
        if (!ess.getWarps().isWarp(warpName)) {
            throw new SignException("warpNotExist");
        }
        final String group = sign.getLine(2);
        if ("Everyone".equalsIgnoreCase(group) || "Everybody".equalsIgnoreCase(group)) {
            sign.setLine(2, "§2Everyone");
        }
        return true;
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException {
        final String typedName = sign.getLine(1);
        final String group = sign.getLine(2);

        // The warp may have been deleted or renamed since the sign was written, and the store's own "does not exist"
        // says so where a permission denial for a warp that is gone would send the player to an operator who can fix
        // nothing.
        if (!ess.getWarps().isWarp(typedName)) {
            throw new SignException("warpNotExist");
        }
        final String warpName = ess.getWarps().canonicalName(typedName);

        if (!group.isEmpty()) {
            if (!"§2Everyone".equals(group) && !player.inGroup(group)) {
                throw new SignException("warpUsePermission");
            }
        } else {
            if (ess.getSettings().getPerWarpPermission() && !player.isAuthorized("essence.warps." + warpName)) {
                throw new SignException("warpUsePermission");
            }
        }

        final Trade charge = getTrade(sign, 3, ess);
        final CompletableFuture<Boolean> future = new CompletableFuture<>();
        player.getAsyncTeleport().warp(player, warpName, charge, TeleportCause.PLUGIN, future);
        future.thenAccept(success -> {
            if (success) {
                Trade.log("Sign", "Warp", "Interact", username, null, username, charge, sign.getBlock().getLocation(), player.getMoney(), ess);
            } else {
                player.sendTl("teleportRefused");
            }
        });
        future.exceptionally(e -> {
            ess.showError(player.getSource(), e, "\\ sign: " + signName);
            return false;
        });
        return true;
    }
}
