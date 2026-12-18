package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.FloatUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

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

        ess.getWorth().setPrice(ess, stack, parsePrice(price));
        user.sendTl("worthSet");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        ess.getWorth().setPrice(ess, ess.getItemDb().get(args[0]), parsePrice(args[1]));
        sender.sendTl("worthSet");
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
