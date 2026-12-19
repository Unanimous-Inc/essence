package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.craftbukkit.Inventories;
import dev.essence.core.utils.StringUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

public class Commandpowertool extends EssenceCommand {
    public Commandpowertool() {
        super("powertool");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        final String command = getFinalArg(args, 0);
        final ItemStack itemStack = Inventories.getItemInHand(user.getBase());
        powertool(user.getSource(), user, itemStack, command);
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 3) {
            throw new NotEnoughArgumentsException(sender.tl("powerToolConsoleUsage", commandLabel));
        }

        final User user = getPlayer(server, args, 0, true, true);
        final ItemStack itemStack = ess.getItemDb().get(args[1]);
        final String command = getFinalArg(args, 2);
        powertool(sender, user, itemStack, command);
    }

    protected void powertool(final CommandSource sender, final User user, final ItemStack itemStack, String command) throws Exception {
        // check to see if this is a clear all command
        if (command != null && command.equalsIgnoreCase("d:")) {
            user.clearAllPowertools();
            sender.sendTl("powerToolClearAll");
            return;
        }

        if (itemStack == null || itemStack.getType() == Material.AIR) {
            throw new TranslatableException("powerToolAir");
        }

        final String itemName = itemStack.getType().toString().toLowerCase(Locale.ENGLISH).replaceAll("_", " ");
        final List<String> powertools = user.getPowertool(itemStack) != null ? user.getPowertool(itemStack) : Lists.newArrayList();

        if (command != null && !command.isEmpty()) {
            if (command.equalsIgnoreCase("l:")) {
                if (powertools.isEmpty()) {
                    throw new TranslatableException("powerToolListEmpty", itemName);
                } else {
                    sender.sendTl("powerToolList", StringUtil.joinList(powertools), itemName);
                }
                throw new NoChargeException();
            }
            if (command.startsWith("r:")) {
                command = command.substring(2);
                if (!powertools.contains(command)) {
                    throw new TranslatableException("powerToolNoSuchCommandAssigned", command, itemName);
                }

                powertools.remove(command);
                sender.sendTl("powerToolRemove", command, itemName);
            } else {
                if (command.startsWith("a:")) {
                    if (sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.powertool.append")) {
                        throw new TranslatableException("noPerm", "essence.powertool.append");
                    }
                    command = command.substring(2);
                    if (powertools.contains(command)) {
                        throw new TranslatableException("powerToolAlreadySet", command, itemName);
                    }
                } else if (!powertools.isEmpty()) {
                    // Replace all commands with this one
                    powertools.clear();
                }

                powertools.add(command);
                sender.sendTl("powerToolAttach", StringUtil.joinList(powertools), itemName);
            }
        } else {
            powertools.clear();
            sender.sendTl("powerToolRemoveAll", itemName);
        }

        if (!user.arePowerToolsEnabled()) {
            try {
                user.setPowerToolsEnabled(true);
            } catch (final IllegalStateException refused) {
                ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
                throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
            }
            user.sendTl("powerToolsEnabled");
        }
        try {
            user.setPowertool(itemStack, powertools);
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = Lists.newArrayList("d:", "c:", "l:");

            if (user.isAuthorized("essence.powertool.append")) {
                for (final String command : getCommands(server)) {
                    options.add("a:" + command);
                }
            }

            try {
                final ItemStack itemStack = Inventories.getItemInHand(user.getBase());
                final List<String> powertools = itemStack == null ? null : user.getPowertool(itemStack);
                if (powertools != null) {
                    for (final String tool : powertools) {
                        options.add("r:" + tool);
                    }
                }
            } catch (final Exception ignored) {
            }
            return options;
        } else if (args[0].startsWith("a:")) {
            return tabCompleteCommand(user.getSource(), server, args[0].substring(2), args, 1);
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2) {
            return getItems();
        } else if (args.length == 3) {
            final List<String> options = Lists.newArrayList("d:", "c:", "l:");

            for (final String command : getCommands(server)) {
                options.add("a:" + command);
            }

            try {
                final User user = getPlayer(server, args, 0, true, true);
                final ItemStack itemStack = ess.getItemDb().get(args[1]);
                final List<String> powertools = itemStack == null ? null : user.getPowertool(itemStack);
                if (powertools != null) {
                    for (final String tool : powertools) {
                        options.add("r:" + tool);
                    }
                }
            } catch (final Exception ignored) {
            }
            return options;
        } else if (args[2].startsWith("a:")) {
            return tabCompleteCommand(sender, server, args[2].substring(2), args, 3);
        } else {
            return Collections.emptyList();
        }
    }
}
