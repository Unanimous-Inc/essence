package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.utils.PrimaryThread;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.stream.Collectors;

public class HomesCommand extends EssenceTreeNode {

    @Override
    public String usageArguments() {
        return "<fix|delete> [world]";
    }

    @Override
    protected List<String> permissions() {
        return Arrays.asList("essence.essence.homes.fix", "essence.essence.homes.delete");
    }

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
                ess.runTaskAsynchronously(() -> {
                    // Phase one collects and writes nothing: the prompt is owed the number of players whose homes
                    // match, and a count that walked the store while removing from it would report a number the run
                    // had already changed.
                    final List<PendingHome> removals = new ArrayList<>();
                    // Counted by UUID, not by name: a set of names collapses every user the store cannot name into
                    // one null entry, which reports fewer players than the run is about to act on.
                    final Set<UUID> players = new LinkedHashSet<>();
                    for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                        final User user = ess.getUsers().loadUncachedUser(u);
                        if (user == null) {
                            continue;
                        }
                        for (String homeName : user.getHomes()) {
                            // A world name that is not loaded is a valid filter: the homes that strand players are
                            // exactly the ones recorded in a world that is unloaded or deleted, so the filter compares
                            // the stored world name and never a live world.
                            if (filterByWorld && !args[1].equals(user.getHomeWorld(homeName))) {
                                continue;
                            }
                            removals.add(new PendingHome(user, homeName));
                            players.add(u);
                        }
                    }
                    final int counted = players.size();
                    PrimaryThread.run(ess, () -> {
                        if (filterByWorld) {
                            sender.sendTl("deletingHomesWorldCount", args[1], String.valueOf(counted));
                        } else {
                            sender.sendTl("deletingHomesCount", String.valueOf(counted));
                        }
                        // Phase two is submitted from here, after the prompt is on its way, so the line announces the
                        // work rather than documenting it. It stays off the tick: this unit is the count, and moving
                        // the removals onto the primary thread is its own row.
                        ess.runTaskAsynchronously(() -> this.removeCollected(sender, removals,
                                filterByWorld ? args[1] : null));
                    });
                });
                break;
            default:
                sender.sendMessage("/" + commandLabel + HOMES_USAGE);
                break;
        }
    }

    /**
     * Removes the homes phase one collected, then reports the run, answering every refusal as it happens.
     *
     * @param sender who ran the command
     * @param removals the homes the counting pass matched, in the order it matched them
     * @param world the world the run was filtered to, or null when it was not filtered
     */
    private void removeCollected(final CommandSource sender, final List<PendingHome> removals, final String world) {
        int refused = 0;
        for (final PendingHome removal : removals) {
            if (!this.removeHome(sender, removal.user, removal.home)) {
                refused++;
            }
        }

        // "All homes deleted" belongs to a run that had nothing to report: every refusal above names the home the
        // store kept, so the summary would be the one line contradicting them.
        if (refused != 0) {
            return;
        }
        PrimaryThread.run(ess, () -> {
            if (world != null) {
                sender.sendTl("deletedHomesWorld", world);
            } else {
                sender.sendTl("deletedHomes");
            }
        });
    }

    /** One home the counting pass matched, kept with the user the removal writes through. */
    private static final class PendingHome {
        private final User user;
        private final String home;

        private PendingHome(final User user, final String home) {
            this.user = user;
            this.home = home;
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
            // The caller suppresses fixedHomes once a home is refused, so a failure answered only in the log leaves
            // the operator with "Deleting invalid homes..." and nothing naming the home that is still there.
            ess.getLogger().log(Level.INFO, "Unable to delete home " + home + " for " + user.getName(), notARefusal);
            final String reason = notARefusal.getMessage() == null
                    ? notARefusal.getClass().getSimpleName() : notARefusal.getMessage();
            PrimaryThread.run(ess, () -> sender.sendTl("errorWithMessage",
                    "Could not delete home " + home + " of " + user.getName() + ": " + reason));
            return false;
        }
    }

    @Override
    protected List<String> tabComplete(CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            // Each word here is refused by run() without its own node (essence.essence.homes.fix at :40,
            // essence.essence.homes.delete at :65), so a sender holding only essence.essence was taught to type a
            // sub-command that answers noPerm. MenuNode completes the same way, node by node.
            final List<String> actions = new ArrayList<>();
            if (sender.isAuthorized("essence.essence.homes.fix")) {
                actions.add("fix");
            }
            if (sender.isAuthorized("essence.essence.homes.delete")) {
                actions.add("delete");
            }
            return actions;
        } else if (args.length == 2 && args[0].equalsIgnoreCase("delete")) {
            return Bukkit.getWorlds().stream().map(World::getName).collect(Collectors.toList());
        }

        return Collections.emptyList();
    }
}
