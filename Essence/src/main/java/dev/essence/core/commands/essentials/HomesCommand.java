package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import com.google.common.collect.Lists;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

public class HomesCommand extends EssenceTreeNode {
    private static final String HOMES_USAGE = " homes (fix | delete [world])";

    public HomesCommand() {
        super("homes");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            sender.sendMessage("This sub-command provides a utility to mass-delete homes based on user options:");
            sender.sendMessage("Use \"fix\" to delete all homes inside non-existent or unloaded worlds.");
            sender.sendMessage("Use \"delete\" to delete all existing homes.");
            sender.sendMessage("Use \"delete <worldname>\" to delete all homes inside a specific world.");
            sender.sendMessage("/" + commandLabel + HOMES_USAGE);
            return;
        }

        switch (args[0]) {
            case "fix":
                if (!sender.isAuthorized("essence.essence.homes.fix")) {
                    sender.sendTl("noPerm", "essence.essence.homes.fix");
                    return;
                }

                sender.sendTl("fixingHomes");
                ess.runTaskAsynchronously(() -> {
                    for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                        final User user = ess.getUsers().loadUncachedUser(u);
                        if (user == null) {
                            continue;
                        }
                        for (String homeName : user.getHomes()) {
                            try {
                                if (user.getHome(homeName) == null) {
                                    user.delHome(homeName);
                                }
                            } catch (Exception e) {
                                ess.getLogger().info("Unable to delete home " + homeName + " for " + user.getName());
                            }
                        }
                    }
                    sender.sendTl("fixedHomes");
                });
                break;
            case "delete":
                if (!sender.isAuthorized("essence.essence.homes.delete")) {
                    sender.sendTl("noPerm", "essence.essence.homes.delete");
                    return;
                }

                // A world name that is not loaded is a valid filter: the homes that strand players are exactly the
                // ones recorded in a world that is unloaded or deleted, so deciding existence from a live world
                // lookup refused the case the filter exists for.
                final boolean filterByWorld = args.length >= 2;
                if (filterByWorld) {
                    sender.sendTl("deletingHomesWorld", args[1]);
                } else {
                    sender.sendTl("deletingHomes");
                }
                ess.runTaskAsynchronously(() -> {
                    for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                        final User user = ess.getUsers().loadUncachedUser(u);
                        if (user == null) {
                            continue;
                        }
                        for (String homeName : user.getHomes()) {
                            try {
                                if (!filterByWorld || args[1].equals(user.getHomeWorld(homeName))) {
                                    user.delHome(homeName);
                                }
                            } catch (Exception e) {
                                ess.getLogger().info("Unable to delete home " + homeName + " for " + user.getName());
                            }
                        }
                    }

                    if (filterByWorld) {
                        sender.sendTl("deletedHomesWorld", args[1]);
                    } else {
                        sender.sendTl("deletedHomes");
                    }
                });
                break;
            default:
                sender.sendMessage("/" + commandLabel + HOMES_USAGE);
                break;
        }
    }

    @Override
    protected List<String> tabComplete(CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            return Lists.newArrayList("fix", "delete");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("delete")) {
            return Bukkit.getWorlds().stream().map(World::getName).collect(Collectors.toList());
        }

        return Collections.emptyList();
    }
}
