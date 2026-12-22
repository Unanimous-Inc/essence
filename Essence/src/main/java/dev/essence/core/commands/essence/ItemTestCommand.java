package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.craftbukkit.Inventories;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;

public class ItemTestCommand extends EssenceTreeNode {

    @Override
    protected List<String> permissions() {
        return Collections.emptyList();
    }

    public ItemTestCommand() {
        super(new String[]{"itemtest"}, true);
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.itemtest") || args.length < 1 || !sender.isPlayer()) {
            return;
        }

        final Player player = sender.getPlayer();
        assert player != null;

        switch (args[0]) {
            case "slot": {
                if (args.length < 2) {
                    return;
                }
                player.getInventory().setItem(Integer.parseInt(args[1]), new ItemStack(Material.DIRT));
                break;
            }
            case "overfill": {
                sender.sendMessage(Inventories.addItem(player, 42, false, new ItemStack(Material.DIAMOND_SWORD, 1), new ItemStack(Material.DIRT, 32), new ItemStack(Material.DIRT, 32)).toString());
                break;
            }
            case "overfill2": {
                if (args.length < 3) {
                    return;
                }
                final boolean armor = Boolean.parseBoolean(args[1]);
                final boolean add = Boolean.parseBoolean(args[2]);
                final ItemStack[] items = new ItemStack[]{new ItemStack(Material.DIAMOND_SWORD, 1), new ItemStack(Material.DIRT, 32), new ItemStack(Material.DIRT, 32), new ItemStack(Material.DIAMOND_HELMET, 4), new ItemStack(Material.CHAINMAIL_LEGGINGS, 1)};
                if (Inventories.hasSpace(player, 0, armor, items)) {
                    if (add) {
                        sender.sendMessage(Inventories.addItem(player, 0, armor, items).toString());
                    }
                    sender.sendMessage("SO MUCH SPACE!");
                } else {
                    sender.sendMessage("No space!");
                }
                break;
            }
            case "remove": {
                if (args.length < 2) {
                    return;
                }
                Inventories.removeItemExact(player, new ItemStack(Material.PUMPKIN, 1), Boolean.parseBoolean(args[1]));
                break;
            }
            default: {
                break;
            }
        }
    }
}
