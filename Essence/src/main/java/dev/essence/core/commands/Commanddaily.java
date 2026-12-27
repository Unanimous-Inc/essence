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
import dev.essence.core.User;
import dev.essence.core.rewards.Rewards;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/** Claims the player's daily login reward, one per cooldown, growing with the streak. */
public class Commanddaily extends EssenceCommand {

    public Commanddaily() {
        super("daily");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length > 0) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final User user = this.ess.getUser(sender.getPlayer());
        final Rewards rewards = ((Essence) this.ess).getRewards();
        final Rewards.DailyClaim claim = rewards.claimDaily(user.getBase().getUniqueId(), user.getName(),
                rewards.multiplierFor(user));
        if (!claim.isGranted()) {
            sender.sendTl("rewardsDailyCooldown", DateUtil.formatDateDiff(System.currentTimeMillis() + claim.getRemainingMillis()));
            return;
        }
        final UUID id = user.getBase().getUniqueId();
        try {
            user.giveMoney(claim.getAmount());
        } catch (final MaxMoneyException refused) {
            revert(rewards, id, claim.getPrevious(), user.getName());
            throw new TranslatableException("rewardsDailyNoRoom", claim.getAmount().toPlainString());
        } catch (final RuntimeException failed) {
            Essence.getWrappedLogger().log(Level.WARNING, "the daily reward for " + user.getName()
                    + " could not be paid, so the claim was put back: " + failed.getMessage(), failed);
            revert(rewards, id, claim.getPrevious(), user.getName());
            throw new TranslatableException("rewardsDailyFailed");
        }
        sender.sendTl("rewardsDailyClaimed", claim.getStreak(), claim.getAmount().toPlainString());
    }

    private static void revert(final Rewards rewards, final UUID id, final Rewards.Entry previous, final String name) {
        try {
            rewards.revert(id, previous);
        } catch (final RuntimeException refused) {
            Essence.getWrappedLogger().log(Level.SEVERE, "rewards.yml refused to put back " + name
                    + "'s record after an unpaid claim: " + refused.getMessage(), refused);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        return Collections.emptyList();
    }
}
