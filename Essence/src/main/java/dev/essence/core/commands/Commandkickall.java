package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.Server;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

import static dev.essence.core.I18n.tlLiteral;

public class Commandkickall extends EssenceCommand {
    public Commandkickall() {
        super("kickall");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        String kickReason = args.length > 0 ? getFinalArg(args, 0) : ess.getAdventureFacet().miniToLegacy(tlLiteral("kickDefault"));
        kickReason = FormatUtil.replaceFormat(kickReason.replace("\\n", "\n").replace("|", "\n"));

        int considered = 0;
        int kicked = 0;
        final List<String> exempt = new ArrayList<>();
        for (final Player onlinePlayer : ess.getOnlinePlayers()) {
            if (sender.isPlayer() && onlinePlayer.getName().equalsIgnoreCase(sender.getPlayer().getName())) {
                continue;
            }
            considered++;
            if (ess.getUser(onlinePlayer).isAuthorized("essence.kickall.exempt")) {
                exempt.add(onlinePlayer.getName());
                continue;
            }
            onlinePlayer.kickPlayer(kickReason);
            kicked++;
        }
        if (exempt.isEmpty()) {
            sender.sendTl("kickAllCounted", kicked, considered);
        } else {
            sender.sendTl("kickAllSkipped", kicked, considered, String.join(", ", exempt));
        }
    }
}
