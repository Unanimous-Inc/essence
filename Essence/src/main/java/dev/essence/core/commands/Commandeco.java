package dev.essence.core.commands;

import dev.essence.core.ChargeException;
import dev.essence.core.CommandSource;
import dev.essence.core.EconomyGuard;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.core.utils.NumberUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserBalanceUpdateEvent;
import dev.essence.legacy.provider.PlayerLocaleProvider;
import org.bukkit.Server;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

public class Commandeco extends EssenceLoopCommand {

    public Commandeco() {
        super("eco");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        EconomyGuard.requireEnabled(this.ess);
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }

        final EcoCommands cmd;
        final BigDecimal amount;
        try {
            cmd = EcoCommands.valueOf(args[0].toUpperCase(Locale.ENGLISH));
            if (cmd != EcoCommands.RESET && args.length < 3) {
                // The amount is args[2] for give, take and set; reading it before saying so reached the usage
                // line through an index-out-of-bounds instead of through the check the shape deserves.
                throw new NotEnoughArgumentsException();
            }
            if (cmd != EcoCommands.RESET && args[2].endsWith("%")) {
                throw new TranslatableException("ecoPercentNotSupported");
            }
            if (cmd != EcoCommands.RESET && args[2].trim().startsWith("-")) {
                // The strict parser strips the sign and refuses the leftover '-' as an unknown unit, which reads as
                // "Invalid Modifier." on a money command; name the real problem instead.
                throw new TranslatableException("ecoAmountNegative");
            }
            if (cmd == EcoCommands.RESET) {
                amount = ess.getSettings().getStartingBalance();
            } else if (sender.isPlayer() && ess.getSettings().isPerPlayerLocale()) {
                final String playerLocale = ess.provider(PlayerLocaleProvider.class).getLocale(sender.getPlayer());
                amount = NumberUtil.parseStringToBDecimalStrict(args[2], ess.getUser(sender.getPlayer()).getPlayerLocale(playerLocale));
            } else {
                amount = NumberUtil.parseStringToBDecimalStrict(args[2]);
            }
            if ((cmd == EcoCommands.GIVE || cmd == EcoCommands.TAKE) && amount.signum() == 0) {
                // Both stores return on a zero amount before any state changes, and nothing on this path said so: the
                // sender read no line at all, which is what a command that never ran looks like. A set or a reset to
                // zero is a real write and answers for itself, so only the two movements are refused here.
                throw new TranslatableException("ecoAmountZero");
            }
        } catch (final TranslatableException ex) {
            throw ex;
        } catch (final Exception ex) {
            throw new NotEnoughArgumentsException(ex);
        }

        if (cmd == EcoCommands.RESET && args.length > 2) {
            // A reset reads no amount, so a figure typed after the name was dropped in silence while the account
            // went to the starting balance: the usage line is the answer, and no balance moves.
            throw new NotEnoughArgumentsException();
        }

        loopOfflinePlayersConsumer(server, sender, false, true, args[1], player -> {
            switch (cmd) {
                case GIVE: {
                    try {
                        player.giveMoney(amount, sender, UserBalanceUpdateEvent.Cause.COMMAND_ECO);
                    } catch (final IllegalStateException refused) {
                        // giveMoney writes the balance through setMoney, which puts it back when the file refuses the
                        // write: this account is where it was. Letting the refusal out ended the selector with the
                        // dispatcher's "that command failed" and no name, and every later account went unpaid.
                        ess.getLogger().log(Level.WARNING, "Could not pay " + amount + " to "
                                + player.getName() + ", whose user file refused the write: " + refused.getMessage(),
                                refused);
                        ess.showError(sender, new TranslatableException("setBalRefused", player.getDisplayName()),
                                commandLabel);
                    } catch (final MaxMoneyException atTheCap) {
                        // giveMoney writes nothing when the balance would pass the limit, so this account is untouched
                        // and the rest of the selector still has to be offered the amount: one refusal used to end the
                        // run, and a sentence that names no account cannot say which of them was skipped.
                        ess.showError(sender, new TranslatableException("maximumBalanceErrorOther",
                                player.getDisplayName(),
                                AdventureUtil.parsed(NumberUtil.displayCurrency(ess.getSettings().getMaxMoney(), ess))),
                                commandLabel);
                    }
                    break;
                }
                case TAKE: {
                    if (player.getMoney().subtract(amount).compareTo(ess.getSettings().getMinMoney()) >= 0) {
                        try {
                            player.takeMoney(amount, sender, UserBalanceUpdateEvent.Cause.COMMAND_ECO);
                        } catch (final IllegalStateException refused) {
                            // Same door as the give above and the same answer: the store put the balance back, so this
                            // account is untouched and the run has only to say which one it skipped.
                            ess.getLogger().log(Level.WARNING, "Could not take " + amount + " from "
                                    + player.getName() + ", whose user file refused the write: " + refused.getMessage(),
                                    refused);
                            ess.showError(sender, new TranslatableException("setBalRefused", player.getDisplayName()),
                                    commandLabel);
                        }
                    } else {
                        ess.showError(sender, new TranslatableException("minimumBalanceErrorOther",
                                player.getDisplayName(),
                                AdventureUtil.parsed(NumberUtil.displayCurrency(ess.getSettings().getMinMoney(), ess))),
                                commandLabel);
                    }
                    break;
                }
                case RESET:
                case SET: {
                    final BigDecimal minBal = ess.getSettings().getMinMoney();
                    final BigDecimal maxBal = ess.getSettings().getMaxMoney();
                    final boolean underMin = amount.compareTo(minBal) < 0;
                    final boolean aboveMax = amount.compareTo(maxBal) > 0;
                    try {
                        player.setMoney(underMin ? minBal : aboveMax ? maxBal : amount, UserBalanceUpdateEvent.Cause.COMMAND_ECO);
                        player.sendTl("setBal", AdventureUtil.parsed(NumberUtil.displayCurrency(player.getMoney(), ess)));
                        sender.sendTl("setBalOthers", player.getDisplayName(), AdventureUtil.parsed(NumberUtil.displayCurrency(player.getMoney(), ess)));
                    } catch (final IllegalStateException refused) {
                        // The store puts back the balance it could not write, so this account is where it was and the
                        // rest of the selector still has to be written: one refused file used to end the whole command,
                        // and the sender read the dispatcher's "that command failed" instead of a name it could act on.
                        ess.showError(sender, new TranslatableException("setBalRefused", player.getDisplayName()),
                                commandLabel);
                    }
                    break;
                }
            }
        });
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) throws NotEnoughArgumentsException, PlayerExemptException, ChargeException, MaxMoneyException {

    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = Lists.newArrayList();
            for (final EcoCommands command : EcoCommands.values()) {
                options.add(command.name().toLowerCase(Locale.ENGLISH));
            }
            return options;
        } else if (args.length == 2) {
            return getPlayers(sender);
        } else if (args.length == 3 && !args[0].equalsIgnoreCase(EcoCommands.RESET.name())) {
            if (args[0].equalsIgnoreCase(EcoCommands.SET.name())) {
                return Lists.newArrayList("0", ess.getSettings().getStartingBalance().toString());
            } else {
                return Lists.newArrayList("1", "10", "100", "1000");
            }
        } else {
            return Collections.emptyList();
        }
    }

    private enum EcoCommands {
        GIVE, TAKE, SET, RESET
    }
}
