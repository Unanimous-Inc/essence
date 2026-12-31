package dev.essence.core.commands;

import dev.essence.core.ChargeException;
import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.NickChangeEvent;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.function.Predicate;

public class Commandnick extends EssenceLoopCommand {
    public Commandnick() {
        super("nick");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        if (args.length > 1) {
            if (!user.isAuthorized("essence.nick.others")) {
                // Without the node this fell through to the self path and renamed the sender to the
                // player's name, which reads to the sender as though the player had been renamed.
                throw new TranslatableException("noPerm", "essence.nick.others");
            }
            loopOfflinePlayers(server, user.getSource(), false, true, args[0], formatNickname(user, args[1]).split(" "));
        } else {
            updatePlayer(server, user.getSource(), user, formatNickname(user, args[0]).split(" "));
        }
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        loopOfflinePlayers(server, sender, false, true, args[0], formatNickname(null, args[1]).split(" "));
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User target, final String[] args) throws NotEnoughArgumentsException, ChargeException {
        final String nick = args[0];
        if ("off".equalsIgnoreCase(nick)) {
            if (setNickname(server, sender, target, null)) {
                target.sendTl("nickNoMore");
            }
        } else if (target.getName().equalsIgnoreCase(nick)) {
            if (setNickname(server, sender, target, nick)) {
                final String strippedDisplay = FormatUtil.stripFormat(target.getDisplayName());
                if (strippedDisplay != null && !strippedDisplay.equalsIgnoreCase(target.getName())) {
                    target.sendTl("nickNoMore");
                }
                target.sendTl("nickSet", ess.getSettings().changeDisplayName() ? target.getDisplayName() : nick);
            }
        } else if (nickInUse(target, nick)) {
            throw new NotEnoughArgumentsException(sender.tl("nickInUse"));
        } else if (setNickname(server, sender, target, nick)) {
            target.sendTl("nickSet", ess.getSettings().changeDisplayName() ? target.getDisplayName() : nick);
        }
    }

    private String formatNickname(final User user, final String nick) throws Exception {
        final String newNick = user == null ? FormatUtil.replaceFormat(nick) : FormatUtil.formatString(user, "essence.nick", nick);
        if (!newNick.matches(ess.getSettings().getNickRegex()) && user != null && !user.isAuthorized("essence.nick.allowunsafe")) {
            throw new TranslatableException("nickNamesAlpha");
        } else if (getNickLength(newNick) > ess.getSettings().getMaxNickLength()) {
            throw new TranslatableException("nickTooLong");
        } else if (FormatUtil.stripFormat(newNick).length() < 1) {
            throw new TranslatableException("nickNamesAlpha");
        } else if (user != null && user.isAuthorized("essence.nick.changecolors") && !user.isAuthorized("essence.nick.changecolors.bypass") && !FormatUtil.stripFormat(newNick).equals(user.getName()) && !nick.equalsIgnoreCase("off")) {
            throw new TranslatableException("nickNamesOnlyColorChanges");
        } else if (user != null && !user.isAuthorized("essence.nick.blacklist.bypass") && isNickBanned(newNick)) {
            throw new TranslatableException("nickNameBlacklist", nick);
        }
        return newNick;
    }

    private boolean isNickBanned(final String newNick) {
        for (final Predicate<String> predicate : ess.getSettings().getNickBlacklist()) {
            if (predicate.test(newNick)) {
                return true;
            }
        }
        return false;
    }

    private int getNickLength(final String nick) {
        if (ess.getSettings().ignoreColorsInMaxLength()) {
            return FormatUtil.stripFormat(nick).length();
        }
        return FormatUtil.unformatString(nick).length();
    }

    private boolean nickInUse(final User target, final String nick) {
        final String lowerNick = FormatUtil.stripFormat(nick.toLowerCase(Locale.ENGLISH));
        for (final User onlinePlayer : ess.getOnlineUsers()) {
            if (target.getBase().getName().equals(onlinePlayer.getName())) {
                continue;
            }

            final String matchNick = FormatUtil.stripFormat(onlinePlayer.getNickname());
            if ((matchNick != null && !matchNick.isEmpty() && lowerNick.equals(matchNick.toLowerCase(Locale.ENGLISH))) || lowerNick.equals(onlinePlayer.getName().toLowerCase(Locale.ENGLISH))) {
                return true;
            }
        }
        final User fetchedUser = ess.getUser(lowerNick);
        return fetchedUser != null && fetchedUser != target;
    }

    /**
     * Applies one nickname change and answers whether it happened.
     *
     * <p>A cancelled {@code NickChangeEvent} used to return without a word while the caller went on to print
     * {@code nickSet}, so the player was told the nickname was theirs when another plugin had refused it. The answer
     * is what lets the caller keep every claiming line inside the branch that applied, and the refusal is answered
     * here - to the player, and to a moderator who renamed someone else - because only this method knows the event was
     * cancelled.</p>
     *
     * @return {@code true} when the nickname now holds the requested value
     */
    private boolean setNickname(final Server server, final CommandSource sender, final User target,
            final String nickname) throws ChargeException {
        // Essence fixes upstream #3043: the affected user is the player whose
        // nickname changes, and the controller is the command sender.
        final NickChangeEvent nickEvent = new NickChangeEvent(target, sender.getUser(), nickname);
        server.getPluginManager().callEvent(nickEvent);
        if (nickEvent.isCancelled()) {
            target.sendTl("cancelledByAPlugin");
            if (!sender.isPlayer() || !sender.getPlayer().equals(target.getBase())) {
                sender.sendTl("cancelledByAPlugin");
            }
            return false;
        }
        try {
            target.setNickname(nickname);
        } catch (final IllegalStateException refused) {
            // ChargeException is the refusal this command family already declares, and it carries the translation:
            // the rename did not happen and the sender is told which write failed.
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            throw new ChargeException("errorWithMessage", refused.getMessage());
        }
        target.setDisplayNick();
        if (!sender.isPlayer() || !sender.getPlayer().equals(target.getBase())) {
            sender.sendTl("nickChanged");
        }
        return true;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.nick.others")) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
