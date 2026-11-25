package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import static dev.essence.core.I18n.tlLiteral;

public class Commandkickall extends EssentialsCommand {
    public Commandkickall() {
        super("kickall");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        String kickReason = args.length > 0 ? getFinalArg(args, 0) : ess.getAdventureFacet().miniToLegacy(tlLiteral("kickDefault"));
        kickReason = FormatUtil.replaceFormat(kickReason.replace("\\n", "\n").replace("|", "\n"));

        for (final Player onlinePlayer : ess.getOnlinePlayers()) {
            if (!sender.isPlayer() || !onlinePlayer.getName().equalsIgnoreCase(sender.getPlayer().getName())) {
                if (!ess.getUser(onlinePlayer).isAuthorized("essentials.kickall.exempt")) {
                    onlinePlayer.kickPlayer(kickReason);
                }
            }
        }
        sender.sendTl("kickedAll");
    }
}
