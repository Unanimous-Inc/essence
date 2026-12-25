package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.BanList;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;

import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandunban extends EssenceCommand {
    public Commandunban() {
        super("unban");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 1) {
            // A word past the name used to be dropped in silence while the ban was lifted, so the moderator believed
            // the whole line they typed had been read.
            throw new NotEnoughArgumentsException();
        }

        String name;
        // Whether this server knows an account by this name at all. A name can be in the ban list without one - a
        // vanilla /ban, or a name banned after the account's data was cleared - and the pardon below still lifts the
        // entry, but the broadcast must not read as though an account the server can name had been let back in.
        boolean neverJoined;
        try {
            final User user = getPlayer(server, args, 0, true, true);
            name = nameOf(user.getName(), args[0]);
            neverJoined = false;
            // A name the plugin knows is not a name that is banned: the pardon, the log line and the broadcast all
            // ran for a player who was never banned, so the server announced an unban that lifted nothing.
            if (!isBanned(server, name)) {
                throw new TranslatableException("playerNotBanned", name);
            }
            pardon(server, name);
        } catch (final PlayerNotFoundException e) {
            // The plugin holds no record of this account. The server still answers two things about it - the name it
            // has, if any, and whether anyone has ever joined under it - and both belong in what the sender reads,
            // because the offline profile's own name is null for a name no account holds and a refusal that said
            // "was never on this server" about an account that has played is a true refusal with a false reason.
            final OfflinePlayer player = server.getOfflinePlayer(args[0]);
            name = nameOf(player.getName(), args[0]);
            neverJoined = !player.hasPlayedBefore();
            if (!isBanned(server, name)) {
                throw new TranslatableException(neverJoined ? "playerNeverOnServer" : "playerNotBanned", name);
            }
            pardon(server, name);
        }

        if (neverJoined) {
            sender.sendTl("userUnknown", name);
        }

        final String senderDisplayName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.displayName();
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("playerUnbanned", senderDisplayName, name)));

        ess.broadcastTl((IUser) null, "essence.ban.notify", "playerUnbanned", senderDisplayName, name);
    }

    /**
     * The name a reply is about: the one the server resolved, or the one the sender typed when the server has none.
     *
     * @param resolved the name the account or the offline profile carries, possibly null
     * @param typed the name the sender typed
     * @return the name to pardon and to name in the answer
     */
    private static String nameOf(final String resolved, final String typed) {
        return resolved == null || resolved.isEmpty() ? typed : resolved;
    }

    private static boolean isBanned(final Server server, final String name) {
        return server.getBanList(BanList.Type.NAME).isBanned(name);
    }

    private static void pardon(final Server server, final String name) {
        server.getBanList(BanList.Type.NAME).pardon(name);
    }
}
