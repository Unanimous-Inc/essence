package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.BanList;
import org.bukkit.Server;

import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandunbanip extends EssenceCommand {
    public Commandunbanip() {
        super("unbanip");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 1) {
            // A word past the address used to be dropped in silence while the ban was lifted, so the moderator
            // believed the whole line they typed had been read.
            throw new NotEnoughArgumentsException();
        }

        String ipAddress;
        if (FormatUtil.validIP(args[0])) {
            ipAddress = args[0];
        } else {
            try {
                final User player = getPlayer(server, args, 0, true, true);
                ipAddress = player.getLastLoginAddress();
            } catch (final PlayerNotFoundException ex) {
                ipAddress = args[0];
            }
        }

        if (ipAddress.isEmpty()) {
            throw new PlayerNotFoundException();
        }

        if (!ess.getServer().getBanList(BanList.Type.IP).isBanned(ipAddress)) {
            // A pardon, a log line and a broadcast for an address the server never banned reads to every moderator
            // as an unban that happened, which is the same announcement /unban stopped making in b711cfb9.
            throw new TranslatableException("ipNotBanned", ipAddress);
        }
        ess.getServer().getBanList(BanList.Type.IP).pardon(ipAddress);
        final String senderDisplayName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.displayName();
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("playerUnbanIpAddress", senderDisplayName, ipAddress)));

        ess.broadcastTl((IUser) null, "essence.banip.notify", "playerUnbanIpAddress", senderDisplayName, ipAddress);
    }
}
