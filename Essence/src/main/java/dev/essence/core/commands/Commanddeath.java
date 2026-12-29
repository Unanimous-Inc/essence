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
import dev.essence.core.death.Deaths;
import dev.essence.core.utils.DurationFormat;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

import java.util.Locale;
import java.util.Map;

/** Handles death-module status, corpse claims and death-ban lifts. */
public class Commanddeath extends EssenceCommand {

    public Commanddeath() {
        super("death");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Deaths deaths = ((Essence) this.ess).getDeaths();
        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            status(sender, deaths);
            return;
        }
        final String sub = args[0].toLowerCase(Locale.ENGLISH);
        if ("claim".equals(sub)) {
            claim(sender, deaths);
            return;
        }
        if ("unban".equals(sub)) {
            unban(server, sender, deaths, args);
            return;
        }
        throw new NotEnoughArgumentsException();
    }

    private void status(final CommandSource sender, final Deaths deaths) throws TranslatableException {
        if (!sender.isPlayer()) {
            sender.sendTl("deathStatusClear");
            return;
        }
        final Long expiry = deaths.banExpiry(sender.getPlayer().getUniqueId());
        final long remaining = expiry == null ? 0L : expiry - System.currentTimeMillis();
        if (remaining > 0L) {
            sender.sendTl("deathBanRemaining", DurationFormat.format(remaining));
            return;
        }
        sender.sendTl("deathStatusClear");
    }

    private void claim(final CommandSource sender, final Deaths deaths) throws TranslatableException {
        if (!sender.isAuthorized("essence.death.corpse")) {
            throw new TranslatableException("noPerm", "essence.death.corpse");
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final User user = ((Essence) this.ess).getUser(sender.getPlayer());
        final Deaths.Corpse corpse;
        try {
            corpse = deaths.takeCorpse(user.getUUID());
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("deathCorpseWriteRefused");
        }
        if (corpse == null) {
            throw new TranslatableException("deathCorpseEmpty");
        }
        for (final ItemStack item : corpse.items()) {
            final Map<Integer, ItemStack> leftover = user.getBase().getInventory().addItem(item);
            for (final ItemStack rest : leftover.values()) {
                user.getBase().getWorld().dropItemNaturally(user.getBase().getLocation(), rest);
            }
        }
        sender.sendTl("deathCorpseClaimed");
    }

    private void unban(final Server server, final CommandSource sender, final Deaths deaths, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.death.admin")) {
            throw new TranslatableException("noPerm", "essence.death.admin");
        }
        if (args.length != 2) {
            throw new NotEnoughArgumentsException();
        }
        final User target = getPlayer(server, sender, args, 1);
        try {
            deaths.unban(target.getUUID());
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("deathCorpseWriteRefused");
        }
        sender.sendTl("deathBanLifted", target.getName());
    }
}
