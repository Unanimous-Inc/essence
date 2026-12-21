package dev.essence.core.commands;

import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.NumberUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.ChatColor;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandsell extends EssenceCommand {
    public Commandsell() {
        super("sell");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        BigDecimal totalWorth = BigDecimal.ZERO;
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        if (args[0].equalsIgnoreCase("hand") && !user.isAuthorized("essence.sell.hand")) {
            throw new TranslatableException("sellHandPermission");
        } else if ((args[0].equalsIgnoreCase("inventory") || args[0].equalsIgnoreCase("invent") || args[0].equalsIgnoreCase("all")) && !user.isAuthorized("essence.sell.bulk")) {
            throw new TranslatableException("sellBulkPermission");
        }

        final List<ItemStack> is = ess.getItemDb().getMatching(user, args);
        int count = 0;

        final boolean isBulk = is.size() > 1;

        final List<ItemStack> notSold = new ArrayList<>();
        for (ItemStack stack : is) {
            if (!ess.getSettings().isAllowSellNamedItems()) {
                if (stack.getItemMeta() != null && stack.getItemMeta().hasDisplayName()) {
                    if (isBulk) {
                        notSold.add(stack);
                        continue;
                    }
                    throw new TranslatableException("cannotSellNamedItem");
                }
            }
            try {
                if (stack.getAmount() > 0) {
                    totalWorth = totalWorth.add(sellItem(user, stack, args, isBulk));
                    stack = stack.clone();
                    count++;
                    for (final ItemStack zeroStack : is) {
                        if (zeroStack.isSimilar(stack)) {
                            zeroStack.setAmount(0);
                        }
                    }
                }
            } catch (final Exception e) {
                if (!isBulk) {
                    throw e;
                }
            }
        }
        if (!notSold.isEmpty()) {
            final List<String> names = new ArrayList<>();
            for (final ItemStack stack : notSold) {
                if (stack.getItemMeta() != null) { //This was already validated but IDE still freaks out
                    names.add(stack.getItemMeta().getDisplayName());
                }
            }
            ess.showError(user.getSource(), new TranslatableException("cannotSellTheseNamedItems", String.join(ChatColor.RESET + ", ", names)), commandLabel);
        }
        if (count != 1) {
            final AdventureUtil.ParsedPlaceholder totalWorthStr = AdventureUtil.parsed(NumberUtil.displayCurrency(totalWorth, ess));
            if (args[0].equalsIgnoreCase("blocks")) {
                user.sendTl("totalWorthBlocks", totalWorthStr, totalWorthStr);
            } else {
                user.sendTl("totalWorthAll", totalWorthStr, totalWorthStr);
            }
        }
    }

    private BigDecimal sellItem(final User user, final ItemStack is, final String[] args, final boolean isBulkSell) throws Exception {
        final int amount = ess.getWorth().getAmount(ess, user, is, args, isBulkSell);
        final BigDecimal originalWorth = ess.getWorth().getPrice(ess, is);
        final BigDecimal worth = originalWorth == null ? null : originalWorth.multiply(ess.getSettings().getMultiplier(user));

        if (worth == null) {
            throw new TranslatableException("itemCannotBeSold");
        }

        if (amount <= 0) {
            if (!isBulkSell) {
                user.sendTl("itemSold", AdventureUtil.parsed(NumberUtil.displayCurrency(BigDecimal.ZERO, ess)), BigDecimal.ZERO, is.getType().toString().toLowerCase(Locale.ENGLISH), NumberUtil.displayCurrency(worth, ess));
            }
            return BigDecimal.ZERO;
        }

        final BigDecimal result = worth.multiply(BigDecimal.valueOf(amount));

        //TODO: Prices for Enchantments
        final ItemStack ris = is.clone();
        ris.setAmount(amount);
        if (!Inventories.containsAtLeast(user.getBase(), ris, amount)) {
            // This should never happen.
            throw new IllegalStateException("Trying to remove more items than are available.");
        }
        if (user.getMoney().add(result).compareTo(ess.getSettings().getMaxMoney()) > 0) {
            // The credit after the removal throws MaxMoneyException and leaves the seller paid nothing for items
            // already gone; refuse before the items are taken.
            throw new TranslatableException("maxMoney");
        }
        Inventories.removeItemAmount(user.getBase(), ris, ris.getAmount());
        user.getBase().updateInventory();
        try {
            user.giveMoney(result, null, UserBalanceUpdateEvent.Cause.COMMAND_SELL);
        } catch (final IllegalStateException refused) {
            // The cap is refused above, before anything is taken; this is the other refusal, the one the store answers
            // when the seller's user file will not take the credit. The items are already gone at this point, so the
            // sale is undone by putting them back: without this the seller paid nothing for goods the server kept.
            this.putTheItemsBack(user, ris, refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
        Trade.log("Command", "Sell", "Item", user.getName(), new Trade(ris, ess), user.getName(), new Trade(result, ess), user.getLocation(), user.getMoney(), ess);
        final String typeName = is.getType().toString().toLowerCase(Locale.ENGLISH);
        final AdventureUtil.ParsedPlaceholder worthDisplay = AdventureUtil.parsed(NumberUtil.displayCurrency(worth, ess));
        user.sendTl("itemSold", AdventureUtil.parsed(NumberUtil.displayCurrency(result, ess)), amount, typeName, worthDisplay);
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("itemSoldConsole", user.getName(), typeName, ess.getAdventureFacet().miniToLegacy(NumberUtil.displayCurrency(result, ess)), amount, ess.getAdventureFacet().miniToLegacy(worthDisplay.toString()), user.getDisplayName())));
        return result;
    }

    /**
     * Undoes a sale whose credit the seller's file refused: the stack goes back to its owner, and whatever does not fit
     * drops where they stand, because a refused credit must not cost the seller the goods.
     *
     * <p>In a bulk sell the caller swallows a per-item exception (a stack that cannot be priced does not end the run),
     * so this restore is what that path keeps — the stack returns unsold and no money is minted for it.</p>
     */
    private void putTheItemsBack(final User user, final ItemStack sold, final IllegalStateException refused) {
        ess.getLogger().log(Level.WARNING, "Could not pay " + user.getName() + " for " + sold.getAmount() + " "
                + sold.getType() + ", whose user file refused the credit, so the sale is undone and the stack goes back: "
                + refused.getMessage(), refused);
        try {
            for (final ItemStack leftover : user.getBase().getInventory().addItem(sold).values()) {
                user.getBase().getWorld().dropItemNaturally(user.getBase().getLocation(), leftover);
            }
            user.getBase().updateInventory();
        } catch (final RuntimeException notBack) {
            // The restore is the only thing between a refused credit and a silent loss, so its own failure is named
            // instead of thrown: a second exception here would replace the refusal the seller is owed with a crash,
            // and the log is the only record that these items existed.
            ess.getLogger().log(Level.SEVERE, "the " + sold.getAmount() + " " + sold.getType() + " that "
                    + user.getName() + " was not paid for could not be put back, so it is lost: "
                    + notBack.getMessage(), notBack);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getMatchingItems(args[0]);
        } else if (args.length == 2) {
            return Lists.newArrayList("1", "64");
        } else {
            return Collections.emptyList();
        }
    }
}
