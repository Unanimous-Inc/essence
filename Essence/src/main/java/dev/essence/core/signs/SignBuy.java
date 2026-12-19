package dev.essence.core.signs;

import dev.essence.core.ChargeException;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.api.Economy;
import dev.essence.legacy.api.events.SignTransactionEvent;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;

public class SignBuy extends EssenceSign {
    public SignBuy() {
        super("Buy");
    }

    @Override
    protected boolean onSignCreate(final ISign sign, final User player, final String username, final IEssence ess) throws SignException {
        validateTrade(sign, 1, 2, player, ess);
        validateTrade(sign, 3, ess);
        return true;
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) throws SignException, ChargeException, MaxMoneyException {
        Trade items = getTrade(sign, 1, 2, player, ess);
        Trade charge = getTrade(sign, 3, ess);

        // Check if the player is trying to buy in bulk.
        if (ess.getSettings().isAllowBulkBuySell() && player.getBase().isSneaking()) {
            final ItemStack heldItem = player.getItemInHand();
            // A sign may sell experience, which is a trade with no item stack, and it may be priced in items, which is
            // a trade with no money: "this many of the item the sign names, at this price" says nothing about either,
            // so both sides have to be the kind bulk can scale before the branch reads them. Otherwise the click
            // falls through to the ordinary purchase below.
            if (items.getItemStack() != null && charge.getMoney() != null && items.getItemStack().isSimilar(heldItem)) {
                final int initialItemAmount = items.getItemStack().getAmount();
                final int newItemAmount = heldItem.getAmount();
                final ItemStack item = items.getItemStack();
                item.setAmount(newItemAmount);
                items = new Trade(item, ess);

                final BigDecimal chargeAmount = charge.getMoney();
                // Two thirds of a price is not a terminating decimal, and this divide used to carry no rounding
                // mode at all: a buyer or seller of an odd number of items threw ArithmeticException out of the
                // sign instead of being paid. The economy's own division already says how: Economy.MATH_CONTEXT.
                BigDecimal pricePerSingleItem = chargeAmount.divide(new BigDecimal(initialItemAmount), Economy.MATH_CONTEXT);
                pricePerSingleItem = pricePerSingleItem.multiply(new BigDecimal(newItemAmount));
                charge = new Trade(pricePerSingleItem, ess);
            }
        }

        charge.isAffordableFor(player);
        final SignTransactionEvent signTransactionEvent = new SignTransactionEvent(sign, this, player, items.getItemStack(), SignTransactionEvent.TransactionType.BUY, charge.getMoney());

        ess.getServer().getPluginManager().callEvent(signTransactionEvent);
        if (signTransactionEvent.isCancelled()) {
            return true;
        }
        if (!items.pay(player)) {
            throw new ChargeException("inventoryFull");
        }
        charge.charge(player);
        Trade.log("Sign", "Buy", "Interact", username, charge, username, items, sign.getBlock().getLocation(), player.getMoney(), ess);
        return true;
    }
}
