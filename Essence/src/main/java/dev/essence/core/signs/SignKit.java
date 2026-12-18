package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.Kit;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.commands.NoChargeException;
import dev.essence.legacy.api.IEssence;

import java.util.Locale;

public class SignKit extends EssenceSign {
    public SignKit() {
        super("Kit");
    }

    @Override
    protected boolean onSignCreate(final ISign sign, final User player, final String username, final IEssence ess) throws SignException {
        validateTrade(sign, 3, ess);

        final String kitName = sign.getLine(1).toLowerCase(Locale.ENGLISH).trim();

        if (kitName.isEmpty()) {
            sign.setLine(1, "§dKit name!");
            return false;
        } else {
            try {
                ess.getKits().getKit(kitName);
            } catch (final Exception ex) {
                throw new SignException(ex, "errorWithMessage", ex.getMessage());
            }
            final String group = sign.getLine(2);
            if ("Everyone".equalsIgnoreCase(group) || "Everybody".equalsIgnoreCase(group)) {
                sign.setLine(2, "§2Everyone");
            }
            return true;
        }
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException {
        final String kitName = sign.getLine(1).toLowerCase(Locale.ENGLISH).trim();
        final String group = sign.getLine(2).trim();
        if ((!group.isEmpty() && ("§2Everyone".equals(group) || player.inGroup(group))) || (group.isEmpty() && player.isAuthorized("essence.kits." + kitName))) {
            final Trade charge = getTrade(sign, 3, ess);
            charge.isAffordableFor(player);
            try {
                final Kit kit = new Kit(kitName, ess);
                kit.checkDelay(player);
                // The cooldown is spent only on a claim that handed the kit over: expandItems answers false when it
                // gave nothing (a full inventory, a cancelled KitClaimEvent), and setting the time before it spent the
                // delay for no items - the order /kit itself gives.
                if (!kit.expandItems(player)) {
                    return false;
                }
                kit.setTime(player);
                charge.charge(player);
                Trade.log("Sign", "Kit", "Interact", username, null, username, charge, sign.getBlock().getLocation(), player.getMoney(), ess);
            } catch (final NoChargeException ex) {
                return false;
            } catch (final Exception ex) {
                throw new SignException(ex, "errorWithMessage", ex.getMessage());
            }
            return true;
        } else {
            if (group.isEmpty()) {
                throw new SignException("noKitPermission", "essence.kits." + kitName);
            } else {
                throw new SignException("noKitGroup", group);
            }
        }
    }
}
