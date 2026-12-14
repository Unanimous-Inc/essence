package dev.essence.core.commands;

import dev.essence.core.MetaItemStack;
import dev.essence.core.Potions;
import dev.essence.core.User;
import dev.essence.core.utils.StringUtil;
import dev.essence.core.utils.VersionUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class Commandpotion extends EssenceCommand {
    public Commandpotion() {
        super("potion");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final ItemStack stack = user.getItemInHand();
        if (args.length == 0) {
            final Set<String> potionslist = new TreeSet<>();
            for (final Map.Entry<String, PotionEffectType> entry : Potions.entrySet()) {
                final String potionName = entry.getValue().getName().toLowerCase(Locale.ENGLISH);
                if (potionslist.contains(potionName) || canUsePotion(user, potionName)) {
                    potionslist.add(entry.getKey());
                }
            }
            throw new NotEnoughArgumentsException(user.playerTl("potions", StringUtil.joinList(potionslist.toArray())));
        }

        boolean holdingPotion = stack.getType() == Material.POTION;
        if (!holdingPotion && VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_9_R01)) {
            holdingPotion = stack.getType() == Material.SPLASH_POTION || stack.getType() == Material.LINGERING_POTION || stack.getType() == Material.TIPPED_ARROW;
        }
        if (holdingPotion) {
            PotionMeta pmeta = (PotionMeta) stack.getItemMeta();
            if (args[0].equalsIgnoreCase("clear")) {
                pmeta.clearCustomEffects();
                stack.setItemMeta(pmeta);
            } else if (args[0].equalsIgnoreCase("apply") && user.isAuthorized("essence.potion.apply")) {
                for (final PotionEffect effect : pmeta.getCustomEffects()) {
                    effect.apply(user.getBase());
                }
            } else if (args.length < 3) {
                throw new NotEnoughArgumentsException();
            } else {
                final MetaItemStack mStack = new MetaItemStack(stack);
                for (final String arg : args) {
                    mStack.addPotionMeta(user.getSource(), true, arg, ess);
                }
                if (mStack.completePotion()) {
                    pmeta = (PotionMeta) mStack.getItemStack().getItemMeta();
                    stack.setItemMeta(pmeta);
                } else {
                    user.sendTl("invalidPotion");
                    throw new NotEnoughArgumentsException();
                }
            }
        } else {
            throw new TranslatableException("holdPotion");
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        // Note: this enforces an order of effect power duration splash, which the actual command doesn't have.  But that's fine.
        if (args.length == 1) {
            final List<String> options = Lists.newArrayList();
            options.add("clear");
            if (user.isAuthorized("essence.potion.apply")) {
                options.add("apply");
            }
            for (final Map.Entry<String, PotionEffectType> entry : Potions.entrySet()) {
                final String potionName = entry.getValue().getName().toLowerCase(Locale.ENGLISH);
                if (canUsePotion(user, potionName)) {
                    options.add("effect:" + entry.getKey());
                }
            }
            return options;
        } else if (args.length == 2 && args[0].startsWith("effect:")) {
            return Lists.newArrayList("power:1", "power:2", "power:3", "power:4", "amplifier:0", "amplifier:1", "amplifier:2", "amplifier:3");
        } else if (args.length == 3 && args[0].startsWith("effect:")) {
            final List<String> options = Lists.newArrayList();
            for (final String duration : COMMON_DURATIONS) {
                options.add("duration:" + duration);
            }
            return options;
        } else if (args.length == 4 && args[0].startsWith("effect:")) {
            return Lists.newArrayList("splash:true", "splash:false");
        } else {
            return Collections.emptyList();
        }
    }

    /**
     * The per-potion node is {@code essence.potion.<potion-name>}, matching the other
     * {@code essence.<command>.<qualifier>} nodes. {@code essence.potions.<potion-name>} is the
     * spelling this command checked before the two agreed and stays accepted, so a grant made
     * against it keeps working.
     */
    private static boolean canUsePotion(final User user, final String potionName) {
        return user.isAuthorized("essence.potion." + potionName)
            || user.isAuthorized("essence.potions." + potionName);
    }
}
