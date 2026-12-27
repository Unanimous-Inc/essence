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
import dev.essence.core.enchants.CustomEnchantment;
import dev.essence.core.enchants.EnchantItem;
import dev.essence.core.enchants.Enchants;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lists custom enchantments, gives enchanted books, applies them to a held item and edits their chance. */
public class Commandcustomenchants extends EssenceCommand {

    public Commandcustomenchants() {
        super("customenchants");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final Enchants enchants = ((Essence) this.ess).getEnchants();
        if (args.length == 0) {
            if (enchants.all().isEmpty()) {
                sender.sendTl("enchantsListEmpty");
            } else {
                sender.sendTl("enchantsList", String.join(", ", enchants.all().keySet()));
            }
            return;
        }
        final String sub = args[0].toLowerCase(Locale.ENGLISH);
        if ("give".equals(sub)) {
            give(server, sender, enchants, args);
            return;
        }
        if ("apply".equals(sub)) {
            apply(sender, enchants, args);
            return;
        }
        if ("set".equals(sub)) {
            set(sender, enchants, args);
            return;
        }
        throw new NotEnoughArgumentsException();
    }

    private void give(final Server server, final CommandSource sender, final Enchants enchants, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.enchants.give")) {
            throw new TranslatableException("noPerm", "essence.enchants.give");
        }
        if (args.length < 3 || args.length > 4) {
            throw new NotEnoughArgumentsException();
        }
        final User target = getPlayer(server, sender, args, 1);
        final CustomEnchantment enchant = require(enchants, args[2]);
        final int level = parseLevel(sender, enchants, enchant, args, 3);
        final ItemStack book = EnchantItem.book((Essence) this.ess, enchants, enchant, level);
        final Map<Integer, ItemStack> leftover = target.getBase().getInventory().addItem(book);
        for (final ItemStack rest : leftover.values()) {
            target.getBase().getWorld().dropItemNaturally(target.getBase().getLocation(), rest);
        }
        sender.sendTl("enchantsGiven", target.getName(), enchant.display(), String.valueOf(level));
        target.sendTl("enchantsReceived", enchant.display(), String.valueOf(level));
    }

    private void apply(final CommandSource sender, final Enchants enchants, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.enchants.apply")) {
            throw new TranslatableException("noPerm", "essence.enchants.apply");
        }
        if (args.length < 2 || args.length > 3) {
            throw new NotEnoughArgumentsException();
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        final CustomEnchantment enchant = require(enchants, args[1]);
        final int level = parseLevel(sender, enchants, enchant, args, 2);
        final ItemStack held = sender.getPlayer().getInventory().getItemInMainHand();
        if (held == null || held.getType() == Material.AIR) {
            throw new TranslatableException("enchantsNoItem");
        }
        EnchantItem.apply((Essence) this.ess, enchants, held, enchant, level);
        sender.sendTl("enchantsApplied", enchant.display(), String.valueOf(level));
    }

    private void set(final CommandSource sender, final Enchants enchants, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.enchants.admin")) {
            throw new TranslatableException("noPerm", "essence.enchants.admin");
        }
        if (args.length != 3) {
            throw new NotEnoughArgumentsException();
        }
        final CustomEnchantment enchant = require(enchants, args[1]);
        final double chance;
        try {
            chance = Double.parseDouble(args[2]);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("enchantsChanceInvalid");
        }
        if (chance < 0D || chance > 100D) {
            throw new TranslatableException("enchantsChanceInvalid");
        }
        try {
            enchants.setChance(enchant.getId(), chance);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException("enchantsSaveRefused", enchant.display());
        }
        sender.sendTl("enchantsChanceSet", enchant.display(), String.format(Locale.ENGLISH, "%.1f", chance));
    }

    private CustomEnchantment require(final Enchants enchants, final String id) throws Exception {
        final CustomEnchantment enchant = enchants.get(id);
        if (enchant == null) {
            throw new TranslatableException("enchantsUnknown", id);
        }
        return enchant;
    }

    private int parseLevel(final CommandSource sender, final Enchants enchants, final CustomEnchantment enchant,
            final String[] args, final int index) throws Exception {
        int level = enchant.getMinLevel();
        if (args.length > index) {
            try {
                level = Integer.parseInt(args[index]);
            } catch (final NumberFormatException notANumber) {
                throw levelInvalid(enchant, enchants);
            }
        }
        final int max = Math.min(enchant.getMaxLevel(), enchants.maxLevelCap());
        if (level < enchant.getMinLevel() || level > max) {
            throw levelInvalid(enchant, enchants);
        }
        return level;
    }

    private static TranslatableException levelInvalid(final CustomEnchantment enchant, final Enchants enchants) {
        final int max = Math.min(enchant.getMaxLevel(), enchants.maxLevelCap());
        return new TranslatableException("enchantsLevelInvalid", enchant.display(),
                String.valueOf(enchant.getMinLevel()), String.valueOf(max));
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        final Enchants enchants = ((Essence) this.ess).getEnchants();
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            if (sender.isAuthorized("essence.enchants.give")) {
                options.add("give");
            }
            if (sender.isAuthorized("essence.enchants.apply")) {
                options.add("apply");
            }
            if (sender.isAuthorized("essence.enchants.admin")) {
                options.add("set");
            }
            return options;
        }
        final String sub = args[0].toLowerCase(Locale.ENGLISH);
        if (args.length == 2) {
            if ("give".equals(sub)) {
                return getPlayers(sender);
            }
            if ("apply".equals(sub) || "set".equals(sub)) {
                return new ArrayList<>(enchants.all().keySet());
            }
            return Collections.emptyList();
        }
        if ("give".equals(sub) && args.length == 3) {
            return new ArrayList<>(enchants.all().keySet());
        }
        if (("give".equals(sub) && args.length == 4) || ("apply".equals(sub) && args.length == 3)) {
            final CustomEnchantment enchant = enchants.get(sub.equals("give") ? args[2] : args[1]);
            if (enchant == null) {
                return Collections.emptyList();
            }
            final List<String> levels = new ArrayList<>();
            final int max = Math.min(enchant.getMaxLevel(), enchants.maxLevelCap());
            for (int level = enchant.getMinLevel(); level <= max; level++) {
                levels.add(String.valueOf(level));
            }
            return levels;
        }
        return Collections.emptyList();
    }
}
