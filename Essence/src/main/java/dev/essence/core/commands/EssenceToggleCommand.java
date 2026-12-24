package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import com.google.common.collect.Lists;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class EssenceToggleCommand extends EssenceCommand {
    final String othersPermission;

    public EssenceToggleCommand(final String command, final String othersPermission) {
        super(command);
        this.othersPermission = othersPermission;
    }

    protected void handleToggleWithArgs(final Server server, final User user, final String[] args) throws Exception {
        if (args.length == 1) {
            final Boolean toggle = matchToggleArgument(args[0]);
            if (toggle == null && user.isAuthorized(othersPermission)) {
                toggleOtherPlayers(server, user.getSource(), args);
            } else if (toggle == null && !server.matchPlayer(args[0]).isEmpty()) {
                // A word that names an online player is a target, not a toggle value: without the others node the
                // command flipped the sender's own flag while naming someone else, the one thing the usage promises not
                // to do. A word that matches nobody stays a toggle value, so a misspelt on/off still toggles the sender.
                throw new TranslatableException("noPerm", othersPermission);
            } else {
                togglePlayer(user.getSource(), user, toggle);
            }
        } else if (args.length == 2 && user.isAuthorized(othersPermission)) {
            toggleOtherPlayers(server, user.getSource(), args);
        } else if (args.length > 1 && !user.isAuthorized(othersPermission)) {
            // The sender named a player they may not toggle. Falling through toggled the sender's own flag
            // and said nothing about the player named, which is the one thing the usage line promises.
            throw new TranslatableException("noPerm", othersPermission);
        } else if (args.length > 2) {
            // The command reads a player and at most its toggle word, so a third argument matches no shape it
            // accepts: falling through flipped the sender's own flag while the command named someone else.
            throw new NotEnoughArgumentsException();
        } else {
            togglePlayer(user.getSource(), user, null);
        }
    }

    protected Boolean matchToggleArgument(final String arg) {
        if (arg.equalsIgnoreCase("on") || arg.startsWith("ena") || arg.equalsIgnoreCase("1")) {
            return true;
        } else if (arg.equalsIgnoreCase("off") || arg.startsWith("dis") || arg.equalsIgnoreCase("0")) {
            return false;
        }
        return null;
    }

    protected void toggleOtherPlayers(final Server server, final CommandSource sender, final String[] args) throws PlayerNotFoundException, NotEnoughArgumentsException {
        if (args.length < 1 || args[0].trim().length() < 2) {
            throw new PlayerNotFoundException();
        }
        if (args.length > 2) {
            // A third word used to be dropped in silence, so the console read a toggle as if it had been asked for.
            throw new NotEnoughArgumentsException();
        }

        final boolean skipHidden = sender.isPlayer() && !ess.getUser(sender.getPlayer()).canInteractVanished();
        final List<String> toggled = new ArrayList<>();
        boolean matched = false;
        final List<Player> matchedPlayers = server.matchPlayer(args[0]);
        for (final Player matchPlayer : matchedPlayers) {
            final User player = ess.getUser(matchPlayer);
            if (skipHidden && player.isHidden(sender.getPlayer()) && player.isHiddenFrom(sender.getPlayer())) {
                continue;
            }
            matched = true;
            final Boolean toggle = args.length > 1 ? matchToggleArgument(args[1]) : null;
            // Only the players whose flag actually changed are counted. A change another plugin cancelled, or a
            // write that was refused, answered "Toggled" for a player it never touched, and the moderator read a
            // change that had not happened.
            if (this.togglePlayer(sender, player, toggle)) {
                toggled.add(matchPlayer.getName());
            }
        }
        if (!matched) {
            throw new PlayerNotFoundException();
        }
        if (toggled.isEmpty()) {
            // Every change was refused and the command's own refusal has already named why.
            return;
        }
        this.reportToggled(sender, toggled);
    }

    /**
     * Says how many players the word matched, and which, in one line.
     *
     * <p>{@code Server#matchPlayer} matches by prefix, so {@code /god a} flips every player whose name starts with
     * {@code a} and the per-player lines leave the sender to count them. The count is what makes a typo visible: a
     * sender who meant one player reads five names before they read anything else.</p>
     *
     * @param sender the sender to answer
     * @param toggled the players whose flag this call was handed, in the order the server matched them
     */
    private void reportToggled(final CommandSource sender, final List<String> toggled) {
        if (toggled.size() == 1) {
            sender.sendTl("toggledPlayer", toggled.get(0));
        } else {
            sender.sendTl("toggledPlayers", String.valueOf(toggled.size()), String.join(", ", toggled));
        }
    }

    /**
     * Changes one player's flag, and answers whether the change was applied.
     *
     * <p>The answer is what the caller's summary line counts: a change another plugin cancelled, or one whose write
     * was refused, is reported to the sender here and nowhere else, so a false answer must never be counted as done.</p>
     *
     * @param sender the command sender, told about a refusal
     * @param user the player whose flag is changed
     * @param enabled what to set the flag to, or {@code null} to invert it
     * @return {@code true} when the flag now holds {@code enabled}
     */
    protected abstract boolean togglePlayer(CommandSource sender, User user, Boolean enabled) throws NotEnoughArgumentsException;

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            if (user.isAuthorized(othersPermission)) {
                return getPlayers(user);
            } else {
                return Lists.newArrayList("enable", "disable");
            }
        } else if (args.length == 2 && user.isAuthorized(othersPermission)) {
            return Lists.newArrayList("enable", "disable");
        } else {
            return Collections.emptyList();
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2) {
            return Lists.newArrayList("enable", "disable");
        } else {
            return Collections.emptyList();
        }
    }
}
