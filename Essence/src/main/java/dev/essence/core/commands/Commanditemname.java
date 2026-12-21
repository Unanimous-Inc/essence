package dev.essence.core.commands;

import dev.essence.core.User;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.MaterialUtil;
import dev.essence.core.utils.TriState;
import com.google.common.collect.Lists;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.Collections;
import java.util.List;

public class Commanditemname extends EssenceCommand {
    public static final String PERM_PREFIX = "essence.itemname.prevent-type.";

    public Commanditemname() {
        super("itemname");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final ItemStack item = Inventories.getItemInHand(user.getBase());
        if (item == null || MaterialUtil.isAir(item.getType())) {
            user.sendTl("itemnameInvalidItem");
            throw new NoChargeException();
        }

        final TriState wildcard = user.isAuthorizedExact(PERM_PREFIX + "*");
        final TriState material = user.isAuthorizedExact(PERM_PREFIX + item.getType().name().toLowerCase());
        if ((wildcard == TriState.TRUE && material != TriState.FALSE) || ((wildcard != TriState.TRUE) && material == TriState.TRUE)) {
            user.sendTl("itemnameInvalidItem");
            throw new NoChargeException();
        }

        String name = FormatUtil.formatString(user, "essence.itemname", getFinalArg(args, 0)).trim();
        if (name.isEmpty()) {
            name = null;
        }

        final ItemMeta im = item.getItemMeta();
        im.setDisplayName(name);
        item.setItemMeta(im);
        user.sendTl(name == null ? "itemnameClear" : "itemnameSuccess", name);
    }

    @Override
    protected List<String> getTabCompleteOptions(Server server, User user, String commandLabel, String[] args) {
        if (args.length == 1) {
            final ItemStack item = Inventories.getItemInHand(user.getBase());
            if (item != null && !MaterialUtil.isAir(item.getType()) && item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
                return Lists.newArrayList(FormatUtil.unformatString(user, "essence.itemname", item.getItemMeta().getDisplayName()));
            }
        }
        return Collections.emptyList();
    }
}
