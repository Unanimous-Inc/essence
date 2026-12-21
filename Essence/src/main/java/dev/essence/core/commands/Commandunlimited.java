package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;

public class Commandunlimited extends EssenceCommand {
    public Commandunlimited() {
        super("unlimited");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        User target = user;
        if (args.length > 1) {
            if (!user.isAuthorized("essence.unlimited.others")) {
                // Falling through flipped the sender: /unlimited stone Somebody made the player who typed it unlimited
                // in the item they meant to give away, and told them so by their own name.
                throw new TranslatableException("noPerm", "essence.unlimited.others");
            }
            target = getPlayer(server, user, args, 1);
        }

        if (args[0].equalsIgnoreCase("list")) {
            user.sendComponent(ess.getAdventureFacet().deserializeMiniMessage(getList(user, target)));
        } else if (args[0].equalsIgnoreCase("clear")) {
            for (final Material m : new HashSet<>(target.getUnlimited())) {
                if (m == null) {
                    continue;
                }
                toggleUnlimited(user, target, m.toString());
            }
        } else {
            toggleUnlimited(user, target, args[0]);
        }
    }

    private String getList(final User sendTo, final User target) {
        final StringBuilder output = new StringBuilder();
        output.append(sendTo.playerTl("unlimitedItems")).append(" ");
        final Set<Material> items = target.getUnlimited();
        if (items.isEmpty()) {
            output.append(sendTo.playerTl("none"));
        }
        final StringJoiner joiner = new StringJoiner(", ");
        for (final Material material : items) {
            if (material == null) {
                continue;
            }
            joiner.add(material.toString().toLowerCase(Locale.ENGLISH).replace("_", ""));
        }
        output.append(joiner);

        return output.toString();
    }

    private void toggleUnlimited(final User user, final User target, final String item) throws Exception {
        final ItemStack stack = ess.getItemDb().get(item, 1);
        stack.setAmount(Math.min(stack.getType().getMaxStackSize(), 2));

        final String itemname = stack.getType().toString().toLowerCase(Locale.ENGLISH).replace("_", "");
        if (ess.getSettings().permissionBasedItemSpawn() && !user.isAuthorized("essence.unlimited.item-all") && !user.isAuthorized("essence.unlimited.item-" + itemname) && !((stack.getType() == Material.WATER_BUCKET || stack.getType() == Material.LAVA_BUCKET) && user.isAuthorized("essence.unlimited.item-bucket"))) {
            throw new TranslatableException("unlimitedItemPermission", itemname);
        }

        String message = "disableUnlimited";
        boolean enableUnlimited = false;
        if (!target.hasUnlimited(stack)) {
            message = "enableUnlimited";
            enableUnlimited = true;
        }

        try {
            target.setUnlimited(stack, enableUnlimited);
        } catch (final IllegalStateException refused) {
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }

        if (enableUnlimited && !Inventories.containsAtLeast(target.getBase(), stack, stack.getAmount())) {
            Inventories.addItem(target.getBase(), stack);
        }

        if (user != target) {
            user.sendTl(message, itemname, target.getDisplayName());
            // The giver's sentence names no actor, which reads fine to the giver and uselessly to the receiver: it
            // was a third-person line about themselves. Say who did it, the way /skull does for the second party.
            target.sendTl("enableUnlimited".equals(message) ? "enableUnlimitedOther" : "disableUnlimitedOther",
                    user.getDisplayName(), itemname);
        } else {
            target.sendTl(message, itemname, target.getDisplayName());
        }
        target.setUnlimited(stack, enableUnlimited);
    }
}
