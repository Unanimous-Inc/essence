package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.Trade;
import dev.essence.core.Trade.OverflowType;
import dev.essence.core.User;
import dev.essence.core.api.Economy;
import dev.essence.legacy.api.events.SignTransactionEvent;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;

public class SignSell extends EssenceSign {
    public SignSell() {
        super("Sell");
    }

    @Override
    protected boolean onSignCreate(final ISign sign, final User player, final String username, final IEssence ess) throws SignException {
        validateTrade(sign, 1, 2, player, ess);
        validateTrade(sign, 3, ess);
        return true;
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException, MaxMoneyException {
        Trade charge = getTrade(sign, 1, 2, player, ess);
        Trade money = getTrade(sign, 3, ess);

        // Check if the player is trying to sell in bulk.
        if (ess.getSettings().isAllowBulkBuySell() && player.getBase().isSneaking()) {
            final ItemStack heldItem = player.getItemInHand();
            // An exp sign's trade carries no item at all, and "this many of the item the sign names" says nothing about
            // an experience sale: the click falls through to the ordinary trade below rather than reading a null side.
            if (charge.getItemStack() != null && charge.getItemStack().isSimilar(heldItem)) {
                final int initialItemAmount = charge.getItemStack().getAmount();
                final int newItemAmount = heldItem.getAmount();
                final ItemStack item = charge.getItemStack();
                item.setAmount(newItemAmount);
                charge = new Trade(item, ess);

                final BigDecimal chargeAmount = money.getMoney();
                // Two thirds of a price is not a terminating decimal, and this divide used to carry no rounding
                // mode at all: a buyer or seller of an odd number of items threw ArithmeticException out of the
                // sign instead of being paid. The economy's own division already says how: Economy.MATH_CONTEXT.
                BigDecimal pricePerSingleItem = chargeAmount.divide(new BigDecimal(initialItemAmount), Economy.MATH_CONTEXT);
                pricePerSingleItem = pricePerSingleItem.multiply(new BigDecimal(newItemAmount));
                pricePerSingleItem = pricePerSingleItem.multiply(ess.getSettings().getMultiplier(player));
                money = new Trade(pricePerSingleItem, ess);
            }
        }

        charge.isAffordableFor(player);

        final SignTransactionEvent signTransactionEvent = new SignTransactionEvent(sign, this, player, charge.getItemStack(), SignTransactionEvent.TransactionType.SELL, money.getMoney());
        ess.getServer().getPluginManager().callEvent(signTransactionEvent);
        if (signTransactionEvent.isCancelled()) {
            return false;
        }

        money.pay(player, OverflowType.DROP);
        charge.charge(player);
        Trade.log("Sign", "Sell", "Interact", username, charge, username, money, sign.getBlock().getLocation(), player.getMoney(), ess);
        return true;
    }
}
