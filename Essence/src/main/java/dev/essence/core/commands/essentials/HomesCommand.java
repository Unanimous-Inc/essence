package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.utils.PrimaryThread;
import com.google.common.collect.Lists;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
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
                    int refused = 0;
                    for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                        final User user = ess.getUsers().loadUncachedUser(u);
                        if (user == null) {
                            continue;
                        }
                        for (String homeName : user.getHomes()) {
                            if (user.getHome(homeName) == null && !this.removeHome(sender, user, homeName)) {
                                refused++;
                            }
                        }
                    }
                    if (refused == 0) {
                        PrimaryThread.run(ess, () -> sender.sendTl("fixedHomes"));
                    }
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
                    int refused = 0;
                    for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                        final User user = ess.getUsers().loadUncachedUser(u);
                        if (user == null) {
                            continue;
                        }
                        for (String homeName : user.getHomes()) {
                            if ((!filterByWorld || args[1].equals(user.getHomeWorld(homeName)))
                                    && !this.removeHome(sender, user, homeName)) {
                                refused++;
                            }
                        }
                    }

                    // "All homes deleted" belongs to a run that had nothing to report: every refusal above names the
                    // home the store kept, so the summary would be the one line contradicting them.
                    if (refused != 0) {
                        return;
                    }
                    PrimaryThread.run(ess, () -> {
                        if (filterByWorld) {
                            sender.sendTl("deletedHomesWorld", args[1]);
                        } else {
                            sender.sendTl("deletedHomes");
                        }
                    });
                });
                break;
            default:
                sender.sendMessage("/" + commandLabel + HOMES_USAGE);
                break;
        }
    }

    /**
     * Removes one home, answering the sender with the refusal instead of counting it as deleted.
     *
     * <p>{@code User#delHome} writes before it serves and puts the home back when the file refuses the write, so a
     * refused removal leaves the home in place. Reporting the run as complete over it was the one thing an admin
     * could not see: the home is still there, still listed, and still claimable.</p>
     *
     * @param sender who ran the command
     * @param user the player whose home is being removed
     * @param home the home's name
     * @return true when the removal happened, false when the player's file refused it
     */
    private boolean removeHome(final CommandSource sender, final User user, final String home) {
        try {
            user.delHome(home);
            return true;
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            PrimaryThread.run(ess, () -> sender.sendTl("errorWithMessage", refused.getMessage()));
            return false;
        } catch (final Exception notARefusal) {
            ess.getLogger().info("Unable to delete home " + home + " for " + user.getName());
            return false;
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
