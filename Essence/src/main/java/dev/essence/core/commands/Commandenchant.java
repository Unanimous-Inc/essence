package dev.essence.core.commands;

import dev.essence.core.Enchantments;
import dev.essence.core.MetaItemStack;
import dev.essence.core.User;
import dev.essence.core.utils.StringUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class Commandenchant extends EssenceCommand {
    public Commandenchant() {
        super("enchant");
    }

    //TODO: Implement charge costs: final Trade charge = new Trade("enchant-" + enchantmentName, ess);
    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final ItemStack stack = user.getItemInHand();
        if (stack == null || stack.getType() == Material.AIR) {
            throw new TranslatableException("nothingInHand");
        }

        if (args.length == 0) {
            final Set<String> usableEnchants = new TreeSet<>();
            for (final Map.Entry<String, Enchantment> entry : Enchantments.entrySet()) {
                final String name = Enchantments.getRealName(entry.getValue());
                if (usableEnchants.contains(name) || (user.isAuthorized("essence.enchantments." + name) && entry.getValue().canEnchantItem(stack))) {
                    usableEnchants.add(entry.getKey());
                }
            }
            throw new NotEnoughArgumentsException(user.playerTl("enchantments", StringUtil.joinList(usableEnchants.toArray())));
        }

        int level = 1;
        if (args.length > 1) {
            try {
                level = Integer.parseInt(args[1]);
            } catch (final NumberFormatException ex) {
                throw new NotEnoughArgumentsException();
            }
        }

        final MetaItemStack metaStack = new MetaItemStack(stack);
        final Enchantment enchantment = metaStack.getEnchantment(user, args[0]);
        final String enchantName = Enchantments.getRealName(enchantment).replace('_', ' ');
        final boolean allowUnsafe = ess.getSettings().allowUnsafeEnchantments() && user.isAuthorized("essence.enchantments.allowunsafe");

        // The item refuses a level outside the enchantment's range by throwing, and MetaItemStack wraps that in a plain
        // Exception: the dispatcher logged a WARNING and filed a Sentry event for every level the player got wrong, and
        // the player was told an internal error had occurred. A level the item will not take is the command's own
        // refusal, and only an unsafe level may exceed the maximum.
        if (level < 0 || (level > enchantment.getMaxLevel() && !allowUnsafe)) {
            throw new TranslatableException("enchantmentLevelNotApplied", enchantName, level);
        }

        metaStack.addEnchantment(user.getSource(), allowUnsafe, enchantment, level);
        stack.setItemMeta(metaStack.getItemStack().getItemMeta());
        user.getBase().updateInventory();
        if (level == 0) {
            user.sendTl("enchantmentRemoved", enchantName);
        } else {
            user.sendTl("enchantmentApplied", enchantName);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            // The run path applies an enchantment only for a sender holding essence.enchantments.<name>, so
            // the completion offers the same set rather than every enchantment in the game.
            final List<String> offerable = new ArrayList<>();
            for (final Map.Entry<String, Enchantment> entry : Enchantments.entrySet()) {
                if (user.isAuthorized("essence.enchantments." + Enchantments.getRealName(entry.getValue()))) {
                    offerable.add(entry.getKey());
                }
            }
            return offerable;
        } else if (args.length == 2) {
            final Enchantment enchantment = Enchantments.getByName(args[0]);
            if (enchantment == null) {
                return Collections.emptyList();
            }
            final int min = enchantment.getStartLevel();
            final int max = enchantment.getMaxLevel();
            final List<String> options = Lists.newArrayList();
            for (int i = min; i <= max; i++) {
                options.add(Integer.toString(i));
            }
            return options;
        } else {
            return Collections.emptyList();
        }
    }
}
