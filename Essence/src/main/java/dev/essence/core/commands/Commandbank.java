/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.core.User;
import dev.essence.core.banks.Banks;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import org.bukkit.Server;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The currency bank: balances, deposits, withdrawals and what the interest schedule will pay.
 *
 * <p>A deposit takes the primary money for the currency's rate and writes the wallet first; if the wallet write is
 * refused the money is not taken. A withdrawal writes the wallet first and pays the money out after, so a refused
 * write never pays for a balance the player still holds.</p>
 */
public class Commandbank extends EssenceCommand {

    public Commandbank() {
        super("bank");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Banks banks = banks();
        final String action = args.length == 0 ? "balance" : args[0].toLowerCase(Locale.ENGLISH);
        if ("balance".equals(action)) {
            balance(server, sender, banks, args);
            return;
        }
        if ("deposit".equals(action)) {
            change(sender, banks, args, true);
            return;
        }
        if ("withdraw".equals(action)) {
            change(sender, banks, args, false);
            return;
        }
        if ("interest".equals(action)) {
            interest(sender, banks, args);
            return;
        }
        throw new NotEnoughArgumentsException();
    }

    private void balance(final Server server, final CommandSource sender, final Banks banks, final String[] args)
            throws Exception {
        final Banks.Currency only;
        final User target;
        if (args.length >= 3) {
            only = currencyArg(banks, args[1]);
            if (!sender.isAuthorized("essence.banks.others")) {
                throw new TranslatableException("noPerm", "essence.banks.others");
            }
            target = getPlayer(server, sender, args, 2, true);
        } else if (args.length == 2 && banks.currency(args[1]) == null) {
            only = null;
            if (!sender.isAuthorized("essence.banks.others")) {
                throw new TranslatableException("noPerm", "essence.banks.others");
            }
            target = getPlayer(server, sender, args, 1, true);
        } else if (args.length == 2) {
            only = banks.currency(args[1]);
            if (!sender.isPlayer()) {
                throw new TranslatableException("consoleCannotUseCommand");
            }
            target = this.ess.getUser(sender.getPlayer());
        } else {
            only = null;
            if (!sender.isPlayer()) {
                throw new TranslatableException("consoleCannotUseCommand");
            }
            target = this.ess.getUser(sender.getPlayer());
        }
        final List<Banks.Currency> currencies = only == null ? banks.currencies() : Collections.singletonList(only);
        if (currencies.isEmpty()) {
            throw new TranslatableException("bankNoCurrencies");
        }
        sender.sendTl("bankBalanceHeader", target.getName());
        for (final Banks.Currency currency : currencies) {
            sender.sendTl("bankBalanceLine", currency.getId(), currency.getSymbol()
                    + banks.balance(target.getBase().getUniqueId(), currency.getId()).toPlainString());
        }
    }

    private void change(final CommandSource sender, final Banks banks, final String[] args, final boolean deposit)
            throws Exception {
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }
        final Banks.Currency currency = currencyArg(banks, args[1]);
        final BigDecimal amount = amountArg(args[2]);
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final User user = this.ess.getUser(sender.getPlayer());
        final BigDecimal cost = amount.multiply(currency.getRate()).setScale(2, RoundingMode.HALF_UP);
        if (deposit) {
            if (user.getMoney().compareTo(cost) < 0) {
                throw new TranslatableException("bankNotEnoughMoney", cost.toPlainString());
            }
            final BigDecimal after;
            try {
                after = banks.credit(user.getBase().getUniqueId(), currency.getId(), amount);
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().severe("banks.yml refused a deposit: " + refused.getMessage());
                throw new TranslatableException("bankNotSaved");
            }
            user.takeMoney(cost, null, UserBalanceUpdateEvent.Cause.SPECIAL);
            sender.sendTl("bankDeposited", amount.toPlainString(), currency.getId(), after.toPlainString());
            return;
        }
        final BigDecimal held = banks.balance(user.getBase().getUniqueId(), currency.getId());
        if (held.compareTo(amount) < 0) {
            throw new TranslatableException("bankNotEnoughCurrency", held.toPlainString(), currency.getId());
        }
        final BigDecimal after;
        try {
            after = banks.debit(user.getBase().getUniqueId(), currency.getId(), amount);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("banks.yml refused a withdrawal: " + refused.getMessage());
            throw new TranslatableException("bankNotSaved");
        }
        try {
            user.giveMoney(cost);
        } catch (final MaxMoneyException refused) {
            putBack(banks, user, currency.getId(), amount);
            throw new TranslatableException("bankNoRoom", cost.toPlainString());
        }
        sender.sendTl("bankWithdrew", amount.toPlainString(), currency.getId(), after.toPlainString());
    }

    private static void putBack(final Banks banks, final User user, final String currency, final BigDecimal amount) {
        try {
            banks.credit(user.getBase().getUniqueId(), currency, amount);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("banks.yml refused to put back " + user.getName() + "'s " + currency
                    + " wallet: " + refused.getMessage());
        }
    }

    private static void interest(final CommandSource sender, final Banks banks, final String[] args)
            throws TranslatableException {
        final List<Banks.Currency> currencies = new ArrayList<>();
        if (args.length >= 2) {
            currencies.add(currencyArg(banks, args[1]));
        } else {
            currencies.addAll(banks.currencies());
        }
        if (currencies.isEmpty()) {
            throw new TranslatableException("bankNoCurrencies");
        }
        sender.sendTl("bankInterestHeader", banks.interestEnabled()
                ? String.valueOf(banks.interestIntervalMinutes()) : "0");
        for (final Banks.Currency currency : currencies) {
            sender.sendTl("bankInterestLine", currency.getId(), String.valueOf(currency.getInterestPercent()),
                    currency.getInterestCap() > 0.0D
                            ? BigDecimal.valueOf(currency.getInterestCap()).setScale(2, RoundingMode.HALF_UP)
                                    .toPlainString()
                            : "-");
        }
    }

    private Banks banks() {
        return ((Essence) this.ess).getBanks();
    }

    private static Banks.Currency currencyArg(final Banks banks, final String argument) throws TranslatableException {
        final Banks.Currency currency = banks.currency(argument);
        if (currency == null) {
            throw new TranslatableException("bankUnknownCurrency", argument);
        }
        return currency;
    }

    private static BigDecimal amountArg(final String argument) throws TranslatableException {
        final BigDecimal amount;
        try {
            amount = new BigDecimal(argument);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("bankInvalidAmount", argument);
        }
        if (amount.signum() <= 0) {
            throw new TranslatableException("bankInvalidAmount", argument);
        }
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        final Banks banks = banks();
        if (args.length == 1) {
            return Arrays.asList("balance", "deposit", "withdraw", "interest");
        }
        if (args.length == 2) {
            if ("balance".equalsIgnoreCase(args[0])) {
                final List<String> ids = new ArrayList<>();
                for (final Banks.Currency currency : banks.currencies()) {
                    ids.add(currency.getId());
                }
                ids.addAll(getPlayers(sender));
                return ids;
            }
            final List<String> ids = new ArrayList<>();
            for (final Banks.Currency currency : banks.currencies()) {
                ids.add(currency.getId());
            }
            return ids;
        }
        if (args.length == 3 && "balance".equalsIgnoreCase(args[0])) {
            return getPlayers(sender);
        }
        return Collections.emptyList();
    }
}
