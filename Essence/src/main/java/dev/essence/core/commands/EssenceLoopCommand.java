package dev.essence.core.commands;

import dev.essence.core.ChargeException;
import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.StringUtil;
import dev.essence.legacy.api.MaxMoneyException;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

public abstract class EssenceLoopCommand extends EssenceCommand {
    public EssenceLoopCommand(final String command) {
        super(command);
    }

    protected void loopOfflinePlayers(final Server server, final CommandSource sender, final boolean multipleStringMatches, final boolean matchWildcards, final String searchTerm, final String[] commandArgs) throws TranslatableException, NotEnoughArgumentsException {
        loopOfflinePlayersConsumer(server, sender, multipleStringMatches, matchWildcards, searchTerm, user -> updatePlayer(server, sender, user, commandArgs));
    }

    protected void loopOfflinePlayersConsumer(final Server server, final CommandSource sender, final boolean multipleStringMatches, final boolean matchWildcards, final String searchTerm, final UserConsumer userConsumer) throws TranslatableException, NotEnoughArgumentsException {
        if (searchTerm.isEmpty()) {
            throw new PlayerNotFoundException();
        }

        if (sender.isPlayer() && (searchTerm.equals("@s") || searchTerm.equals("@p"))) {
            this.acceptTarget(sender, userConsumer, (User) sender.getUser());
            return;
        }

        final UUID uuid = StringUtil.toUUID(searchTerm);
        if (uuid != null) {
            final User matchedUser = ess.getUser(uuid);
            if (matchedUser == null) {
                throw new PlayerNotFoundException();
            }
            this.acceptTarget(sender, userConsumer, matchedUser);
        } else if (matchWildcards && searchTerm.contentEquals("**")) {
            for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                final User user = ess.getUsers().loadUncachedUser(u);
                if (user != null) {
                    this.acceptTarget(sender, userConsumer, user);
                }
            }
        } else if (matchWildcards && searchTerm.contentEquals("*")) {
            final boolean skipHidden = sender.isPlayer() && !ess.getUser(sender.getPlayer()).canInteractVanished();
            for (final User onlineUser : ess.getOnlineUsers()) {
                if (skipHidden && onlineUser.isHidden(sender.getPlayer()) && onlineUser.isHiddenFrom(sender.getPlayer())) {
                    continue;
                }
                this.acceptTarget(sender, userConsumer, onlineUser);
            }
        } else if (multipleStringMatches) {
            if (searchTerm.trim().length() < 3) {
                throw new PlayerNotFoundException();
            }
            final List<Player> matchedPlayers = server.matchPlayer(searchTerm);
            if (matchedPlayers.isEmpty()) {
                final User matchedUser = getPlayer(server, searchTerm, true, true);
                this.acceptTarget(sender, userConsumer, matchedUser);
            }
            for (final Player matchPlayer : matchedPlayers) {
                final User matchedUser = ess.getUser(matchPlayer);
                this.acceptTarget(sender, userConsumer, matchedUser);
            }
        } else {
            final User user = getPlayer(server, searchTerm, true, true);
            this.acceptTarget(sender, userConsumer, user);
        }
    }

    protected void loopOnlinePlayers(final Server server, final CommandSource sender, final boolean multipleStringMatches, final boolean matchWildcards, final String searchTerm, final String[] commandArgs) throws TranslatableException, NotEnoughArgumentsException {
        loopOnlinePlayersConsumer(server, sender, multipleStringMatches, matchWildcards, searchTerm, user -> updatePlayer(server, sender, user, commandArgs));
    }

    protected void loopOnlinePlayersConsumer(final Server server, final CommandSource sender, final boolean multipleStringMatches, final boolean matchWildcards, final String searchTerm, final UserConsumer userConsumer) throws NotEnoughArgumentsException, TranslatableException {
        if (searchTerm.isEmpty()) {
            throw new PlayerNotFoundException();
        }

        if (sender.isPlayer() && (searchTerm.equals("@s") || searchTerm.equals("@p"))) {
            this.acceptTarget(sender, userConsumer, (User) sender.getUser());
            return;
        }

        final boolean skipHidden = sender.isPlayer() && !ess.getUser(sender.getPlayer()).canInteractVanished();

        if (matchWildcards && (searchTerm.contentEquals("**") || searchTerm.contentEquals("*"))) {
            for (final User onlineUser : ess.getOnlineUsers()) {
                if (skipHidden && onlineUser.isHidden(sender.getPlayer()) && onlineUser.isHiddenFrom(sender.getPlayer())) {
                    continue;
                }
                this.acceptTarget(sender, userConsumer, onlineUser);
            }
        } else if (multipleStringMatches) {
            if (searchTerm.trim().length() < 2) {
                throw new PlayerNotFoundException();
            }
            boolean foundUser = false;
            final List<Player> matchedPlayers = server.matchPlayer(searchTerm);

            if (matchedPlayers.isEmpty()) {
                final String matchText = searchTerm.toLowerCase(Locale.ENGLISH);
                for (final User player : ess.getOnlineUsers()) {
                    if (skipHidden && player.isHidden(sender.getPlayer()) && player.isHiddenFrom(sender.getPlayer())) {
                        continue;
                    }
                    final String displayName = FormatUtil.stripFormat(player.getDisplayName()).toLowerCase(Locale.ENGLISH);
                    if (displayName.contains(matchText)) {
                        foundUser = true;
                        this.acceptTarget(sender, userConsumer, player);
                    }
                }
            } else {
                for (final Player matchPlayer : matchedPlayers) {
                    final User player = ess.getUser(matchPlayer);
                    if (skipHidden && player.isHidden(sender.getPlayer()) && player.isHiddenFrom(sender.getPlayer())) {
                        continue;
                    }
                    foundUser = true;
                    this.acceptTarget(sender, userConsumer, player);
                }
            }
            if (!foundUser) {
                throw new PlayerNotFoundException();
            }
        } else {
            final User player = getPlayer(server, sender, searchTerm);
            this.acceptTarget(sender, userConsumer, player);
        }
    }

    /**
     * Runs the loop's body for one matched target, answering a per-target refusal and carrying on.
     *
     * <p>A command refuses one target by throwing {@link PlayerExemptException}, which carries the sentence to show
     * and usually the name it is about. Letting it out of the loop ended the whole {@code *} run at the first such
     * target, so every player after them was never reached and the sender read one line that could not say who else
     * was skipped. Only that exception is caught: anything else a target's code throws is a failure of the run and
     * must stay loud.</p>
     *
     * @param sender the sender the run answers to
     * @param userConsumer the command's own body for one target
     * @param user the target the loop matched
     */
    private void acceptTarget(final CommandSource sender, final UserConsumer userConsumer, final User user) throws NotEnoughArgumentsException, TranslatableException {
        try {
            userConsumer.accept(user);
        } catch (final PlayerExemptException exempt) {
            this.ess.showError(sender, exempt, this.getName());
        }
    }

    protected abstract void updatePlayer(Server server, CommandSource sender, User user, String[] args) throws NotEnoughArgumentsException, PlayerExemptException, ChargeException, MaxMoneyException;

    @Override
    protected List<String> getPlayers(final CommandSource interactor) {
        final List<String> players = super.getPlayers(interactor);
        players.add("**");
        players.add("*");
        return players;
    }

    @Override
    protected List<String> getPlayers(final User interactor) {
        final List<String> players = super.getPlayers(interactor);
        players.add("**");
        players.add("*");
        return players;
    }

    public interface UserConsumer {
        void accept(User user) throws NotEnoughArgumentsException, TranslatableException;
    }
}
