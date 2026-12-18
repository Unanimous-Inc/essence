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
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        String name;
        try {
            final User user = getPlayer(server, args, 0, true, true);
            name = user.getName();
            // A name the plugin knows is not a name that is banned: the pardon, the log line and the broadcast below
            // all ran for a player who was never banned, so the server announced an unban that lifted nothing.
            if (!ess.getServer().getBanList(BanList.Type.NAME).isBanned(name)) {
                throw new TranslatableException("playerNotBanned", name);
            }
            ess.getServer().getBanList(BanList.Type.NAME).pardon(name);
        } catch (final PlayerNotFoundException e) {
            final OfflinePlayer player = server.getOfflinePlayer(args[0]);
            name = player.getName();
            if (!player.isBanned()) {
                throw new TranslatableException("playerNeverOnServer", args[0]);
            }
            ess.getServer().getBanList(BanList.Type.NAME).pardon(name);
        }

        final String senderDisplayName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.displayName();
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("playerUnbanned", senderDisplayName, name)));

        ess.broadcastTl((IUser) null, "essence.ban.notify", "playerUnbanned", senderDisplayName, name);
    }
}
