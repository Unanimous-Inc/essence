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
import dev.essence.core.taxing.Taxing;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

/** Shows the last tax run and when the next is due, and runs one on demand. */
public class Commandtax extends EssenceCommand {

    private static final String BASE_NODE = "essence.tax";
    private static final String ADMIN_NODE = "essence.tax.admin";

    public Commandtax() {
        super("tax");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        if (!sender.isAuthorized(ADMIN_NODE) && !sender.isAuthorized(BASE_NODE)) {
            throw new TranslatableException("noPerm", ADMIN_NODE);
        }
        final Taxing taxing = ((Essence) this.ess).getTaxing();
        if (args.length > 0 && "run".equalsIgnoreCase(args[0])) {
            final Taxing.Run run;
            try {
                run = taxing.runNow();
            } catch (final IllegalStateException refused) {
                Essence.getWrappedLogger().severe("taxing.yml refused the tax run: " + refused.getMessage());
                throw new TranslatableException("taxNotSaved");
            }
            sender.sendTl("taxRan", String.valueOf(run.taxedPlayers()), money(run.taxTotal()),
                    String.valueOf(run.paidPlayers()), money(run.payoutTotal()));
            return;
        }
        final Taxing.Run last = taxing.lastRun();
        if (last == null) {
            sender.sendTl("taxNone");
        } else {
            sender.sendTl("taxLast", String.valueOf(last.taxedPlayers()), money(last.taxTotal()),
                    String.valueOf(last.paidPlayers()), money(last.payoutTotal()));
        }
        final long next = taxing.nextRunAt();
        if (next > 0L) {
            sender.sendTl("taxNext", DateUtil.formatDateDiff(next));
        } else {
            sender.sendTl("taxOff");
        }
    }

    private String money(final BigDecimal amount) {
        return NumberUtil.displayCurrency(amount == null ? BigDecimal.ZERO : amount, this.ess);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender,
                                                 final String commandLabel, final String[] args) {
        if (args.length == 1 && ((Essence) this.ess).getTaxing() != null) {
            return Collections.singletonList("run");
        }
        return Collections.emptyList();
    }
}
