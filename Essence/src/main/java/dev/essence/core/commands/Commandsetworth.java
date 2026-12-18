package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.FloatUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

import java.util.logging.Level;

public class Commandsetworth extends EssenceCommand {
    public Commandsetworth() {
        super("setworth");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final ItemStack stack;
        final String price;
        if (args.length == 1) {
            stack = user.getItemInHand();
            price = args[0];
        } else {
            stack = ess.getItemDb().get(args[0]);
            price = args[1];
        }

        setPrice(user.getSource(), stack, price);
        user.sendTl("worthSet");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        setPrice(sender, ess.getItemDb().get(args[0]), args[1]);
        sender.sendTl("worthSet");
    }

    /**
     * Writes one item's price and reports a write the disk refused as the refusal it is.
     *
     * <p>{@code Worth#setPrice} rebuilds the price index from the config it just wrote, so a write the disk refused
     * used to leave `/setworth` answering "Worth value set" over a price the index served and {@code worth.yml} did
     * not hold: it survived until the next reload and then vanished.</p>
     *
     * @param sender who asked for the price
     * @param stack the item priced
     * @param price the price as it was typed
     * @throws TranslatableException when the price is not a price, or the file refused the write
     */
    private void setPrice(final CommandSource sender, final ItemStack stack, final String price) throws TranslatableException {
        try {
            ess.getWorth().setPrice(ess, stack, parsePrice(price));
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, "Could not write the price to worth.yml, so it was not set: "
                    + refused.getMessage(), refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
    }

    /**
     * The price the sender typed.
     *
     * <p>{@code Worth#getPrice} reads a price below zero as "this item is not worth anything", so a negative price
     * used to be written to {@code worth.yml} and then be indistinguishable from an item the server does not price:
     * {@code /setworth stone -5} answered "Worth value set" and left stone unsellable. A price that cannot be honoured
     * is refused before anything is written, and a word that is not a number is the sender's mistake rather than
     * {@code Double.parseDouble}'s exception escaping to the dispatcher.</p>
     *
     * @param price the price as it was typed
     * @return the price to write
     * @throws TranslatableException when the argument is not a price
     */
    private static double parsePrice(final String price) throws TranslatableException {
        final double value;
        try {
            value = FloatUtil.parseDouble(price);
        } catch (final NumberFormatException ex) {
            throw new TranslatableException(ex, "invalidNumber");
        }
        if (value < 0) {
            throw new TranslatableException("worthPriceNegative", price);
        }
        return value;
    }
}
