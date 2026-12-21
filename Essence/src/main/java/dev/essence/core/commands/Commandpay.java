package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.EconomyGuard;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.StringUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import dev.essence.legacy.provider.PlayerLocaleProvider;
import org.bukkit.Server;

import java.math.BigDecimal;
import java.text.ParseException;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class Commandpay extends EssenceLoopCommand {
    public Commandpay() {
        super("pay");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        EconomyGuard.requireEnabled(this.ess);
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        final String ogStr = args[1];

        if (ogStr.contains("-")) {
            throw new TranslatableException("payMustBePositive");
        }

        final String sanitizedString = ogStr.replaceAll("[^0-9.]", "");

        if (sanitizedString.isEmpty()) {
            throw new NotEnoughArgumentsException();
        }

        final BigDecimal amount;
        try {
            if (ess.getSettings().isPerPlayerLocale()) {
                final String playerLocale = ess.provider(PlayerLocaleProvider.class).getLocale(user.getBase());
                amount = NumberUtil.parseStringToBDecimalStrict(ogStr, user.getPlayerLocale(playerLocale));
            } else {
                amount = NumberUtil.parseStringToBDecimalStrict(ogStr);
            }
        } catch (final ParseException | InvalidModifierException ex) {
            // A typo is a usage error: the lenient parse used to pay the prefix of '1.2.3' and let a raw
            // InvalidModifierException out of the command for '5abc'.
            throw new NotEnoughArgumentsException(ex);
        }

        if (amount.compareTo(ess.getSettings().getMinimumPayAmount()) < 0) { // Check if amount is less than minimum-pay-amount
            throw new TranslatableException("minimumPayAmount", AdventureUtil.parsed(NumberUtil.displayCurrencyExactly(ess.getSettings().getMinimumPayAmount(), ess)));
        }
        final AtomicBoolean informToConfirm = new AtomicBoolean(false);
        final boolean canPayOffline = user.isAuthorized("essence.pay.offline");
        if (!canPayOffline && args[0].equals("**")) {
            user.sendTl("payOffline");
            return;
        }
        loopOfflinePlayersConsumer(server, user.getSource(), false, user.isAuthorized("essence.pay.multiple"), args[0], player -> {
            try {
                if (player.getBase() != null && (!player.getBase().isOnline() || player.isHidden(user.getBase())) && !canPayOffline) {
                    user.sendTl("payOffline");
                    return;
                }

                if (!player.isAcceptingPay() || (ess.getSettings().isPayExcludesIgnoreList() && player.isIgnoredPlayer(user))) {
                    user.sendTl("notAcceptingPay", player.getDisplayName());
                    return;
                }
                if (user.isPromptingPayConfirm() && !amount.equals(user.getConfirmingPayments().get(player))) { // checks if exists and if command needs to be repeated.
                    // Used to reset confirmations and inform to confirm when a new pay command has been inserted.
                    if (!informToConfirm.get()) {
                        // User hasnt been asked to confirm payment to this player, reset all confirmed payments and ask to confirm again.
                        // Clear previous confirmations to ensure that a new confirmation message is brought up.
                        user.clearConfirmingPayments();
                        informToConfirm.set(true);
                    }
                    user.setConfirmingPayment(player, amount);
                    return;
                }
                if (user.isPromptingPayConfirm() && amount.equals(user.getConfirmingPayments().get(player))
                        && user.isConfirmExpired(user.getConfirmingPaymentsTime())) {
                    // The confirmation for this exact payment aged past the window: drop it and say so instead of
                    // paying on a repeat the player forgot they made.
                    user.clearConfirmingPayments();
                    user.sendTl("confirmationExpired");
                    return;
                }
                user.payUser(player, amount, UserBalanceUpdateEvent.Cause.COMMAND_PAY);
                user.getConfirmingPayments().remove(player);
                Trade.log("Command", "Pay", "Player", user.getName(), new Trade(amount, ess), player.getName(), new Trade(amount, ess), user.getLocation(), user.getMoney(), ess);
            } catch (final MaxMoneyException ex) {
                // payUser has already put the payer's debit back when the receiver's credit was refused at the cap,
                // so only the message is left to send here.
                user.sendTl("maxMoney");
            } catch (final TranslatableException e) {
                // One target's refusal is not the run's: answer for this name in its own words and let the selector
                // continue, so a payment the payer cannot cover skips that name instead of ending the ones behind it.
                ess.showError(user.getSource(), e, commandLabel);
            } catch (final Exception e) {
                ess.showError(user.getSource(), new TranslatableException("errorWithMessage", e.getMessage()), commandLabel);
            }
        });
        if (informToConfirm.get()) {
            final String cmd = "/" + commandLabel + " " + StringUtil.joinList(" ", args);
            user.sendTl("confirmPayment", AdventureUtil.parsed(NumberUtil.displayCurrency(amount, ess)), cmd);
        }
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User player, final String[] args) {

    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2) {
            return Lists.newArrayList(ess.getSettings().getMinimumPayAmount().toString());
        } else {
            return Collections.emptyList();
        }
    }
}
