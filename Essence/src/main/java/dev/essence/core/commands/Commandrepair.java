package dev.essence.core.commands;

import dev.essence.core.ChargeException;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.utils.MaterialUtil;
import dev.essence.core.utils.StringUtil;
import dev.essence.core.utils.VersionUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.IUser;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class Commandrepair extends EssenceCommand {
    public Commandrepair() {
        super("repair");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0 || args[0].equalsIgnoreCase("hand")) {
            repairHand(user);
        } else if (args[0].equalsIgnoreCase("all")) {
            if (!user.isAuthorized("essence.repair.all")) {
                // The missing node used to be folded into the hand branch, so /repair all repaired the held item and
                // answered with the hand line while the player believed every item had been repaired.
                throw new TranslatableException("noPerm", "essence.repair.all");
            }
            final Trade charge = new Trade("repair-all", ess);
            charge.isAffordableFor(user);
            if (!repairAllIfAny(user)) {
                // Nothing needed repairing, so nothing is charged.
                throw new NoChargeException();
            }
            charge.charge(user);
        } else {
            throw new NotEnoughArgumentsException();
        }
    }

    public void repairHand(final User user) throws Exception {
        final ItemStack item = user.getItemInHand();
        if (item == null || item.getType().isBlock() || MaterialUtil.getDamage(item) == 0) {
            throw new TranslatableException("repairInvalidType");
        }

        if (!item.getEnchantments().isEmpty() && !ess.getSettings().getRepairEnchanted() && !user.isAuthorized("essence.repair.enchanted")) {
            throw new TranslatableException("repairEnchanted");
        }

        final String itemName = item.getType().toString().toLowerCase(Locale.ENGLISH);
        final Trade charge = getCharge(item.getType());

        charge.isAffordableFor(user);

        // The check, the repair and the charge are three steps that can disagree: Trade#charge re-reads the balance,
        // so a withdrawal in between refuses a charge the check just allowed. The repair has to go back or the player
        // keeps free work on the server's money.
        final int damageBeforeRepair = MaterialUtil.getDamage(item);
        repairItem(item);

        try {
            charge.charge(user);
        } catch (final ChargeException ex) {
            MaterialUtil.setDamage(item, damageBeforeRepair);
            user.getBase().updateInventory();
            throw ex;
        }
        user.getBase().updateInventory();
        user.sendTl("repair", itemName.replace('_', ' '));
    }

    public void repairAll(final User user) throws Exception {
        repairAllIfAny(user);
    }

    /**
     * Repairs every item it may and answers whether one was repaired, so a caller that takes a price for the run can
     * decline it when every item was refused.
     *
     * @param user whose inventory is repaired
     * @return {@code true} when at least one item was repaired
     * @throws Exception when the run could not be walked
     */
    public boolean repairAllIfAny(final User user) throws Exception {
        final List<String> repaired = new ArrayList<>();
        boolean skippedEnchanted = repairItems(Inventories.getInventory(user.getBase(), false), user, repaired);

        if (user.isAuthorized("essence.repair.armor")) {
            skippedEnchanted |= repairItems(user.getBase().getInventory().getArmorContents(), user, repaired);
        }

        user.getBase().updateInventory();
        if (repaired.isEmpty()) {
            if (skippedEnchanted) {
                // Nothing was repaired and something was refused: the item needed repairing, so repairNone would send
                // the player looking for a fault in their own gear instead of at the rule that refused it.
                user.sendTl("repairEnchanted");
                return false;
            }
            throw new TranslatableException("repairNone");
        }
        user.sendTl("repair", StringUtil.joinList(repaired));
        if (skippedEnchanted) {
            // The reply above names only what was repaired, so without this the refused items are the half of the
            // run the player is never told about - /repair hand refuses the same item with the same explanation.
            user.sendTl("repairEnchanted");
        }
        return true;
    }

    private void repairItem(final ItemStack item) throws Exception {
        final Material material = item.getType();
        if (material.isBlock() || material.getMaxDurability() < 1) {
            throw new TranslatableException("repairInvalidType");
        }

        if (MaterialUtil.getDamage(item) == 0) {
            throw new TranslatableException("repairAlreadyFixed");
        }

        MaterialUtil.setDamage(item, 0);
    }

    private boolean repairItems(final ItemStack[] items, final IUser user, final List<String> repaired) {
        boolean skippedEnchanted = false;
        for (final ItemStack item : items) {
            if (item == null || item.getType().isBlock() || MaterialUtil.getDamage(item) == 0) {
                continue;
            }

            final String itemName = item.getType().toString().toLowerCase(Locale.ENGLISH);
            final Trade charge = getCharge(item.getType());

            try {
                charge.isAffordableFor(user);
            } catch (final ChargeException ex) {
                user.sendMessage(ex.getMessage());
                continue;
            }
            if (!item.getEnchantments().isEmpty() && !ess.getSettings().getRepairEnchanted() && !user.isAuthorized("essence.repair.enchanted")) {
                skippedEnchanted = true;
                continue;
            }

            // The check above, the repair and the charge are three steps that can disagree: Trade#charge re-reads the
            // balance, so a withdrawal in between refuses a charge the check just allowed. The damage goes back and
            // the item stays out of the reply, or the player keeps free work on the server's money.
            final int damageBeforeRepair = MaterialUtil.getDamage(item);
            try {
                repairItem(item);
            } catch (final Exception e) {
                continue;
            }
            try {
                charge.charge(user);
            } catch (final ChargeException ex) {
                MaterialUtil.setDamage(item, damageBeforeRepair);
                user.sendMessage(ex.getMessage());
                continue;
            }
            repaired.add(itemName.replace('_', ' '));
        }
        return skippedEnchanted;
    }

    private Trade getCharge(final Material material) {
        final String itemName = material.toString().toLowerCase(Locale.ENGLISH);
        if (VersionUtil.PRE_FLATTENING) {
            final int itemId = material.getId();
            return new Trade("repair-" + itemName.replace('_', '-'), new Trade("repair-" + itemId, new Trade("repair-item", ess), ess), ess);
        } else {
            return new Trade("repair-" + itemName.replace('_', '-'), new Trade("repair-item", ess), ess);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = Lists.newArrayList("hand");
            if (user.isAuthorized("essence.repair.all")) {
                options.add("all");
            }
            return options;
        } else {
            return Collections.emptyList();
        }
    }
}
