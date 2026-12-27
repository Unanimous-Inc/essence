package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.OfflinePlayerStub;
import dev.essence.core.User;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.BanList;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandban extends EssenceCommand {
    public Commandban() {
        super("ban");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        boolean nomatch = false;
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        User user;
        try {
            user = getPlayer(server, args, 0, true, true);
        } catch (final PlayerNotFoundException e) {
            nomatch = true;
            user = ess.getUser(new OfflinePlayerStub(args[0], ess.getServer()));
        }
        if (!user.getBase().isOnline()) {
            if (sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.ban.offline")) {
                throw new TranslatableException("banExemptOffline");
            }
        } else if (user.isAuthorized("essence.ban.exempt") && sender.isPlayer()) {
            throw new TranslatableException("banExempt");
        }

        final String senderName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.NAME;
        final String senderDisplayName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.displayName();
        final String banReason;
        if (args.length > 1) {
            banReason = FormatUtil.replaceFormat(getFinalArg(args, 1).replace("\\n", "\n").replace("|", "\n"));
        } else {
            banReason = tlLiteral("defaultBanReason");
        }

        ess.getServer().getBanList(BanList.Type.NAME).addBan(user.getName(), banReason, null, senderName);
        dev.essence.core.punishments.PunishmentRecorder.record((dev.essence.core.Essence) ess, sender,
                dev.essence.core.punishments.PunishmentType.BAN, user, banReason, 0L);

        final String banDisplay = tlLiteral("banFormat", banReason, senderDisplayName);

        user.getBase().kickPlayer(ess.getAdventureFacet().miniToLegacy(banDisplay));
        dev.essence.core.metrics.MetricsAccess.increment(ess, dev.essence.core.metrics.MetricsCatalog.MODERATION_PREFIX + "ban");
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("playerBanned", senderDisplayName, user.getName(), banDisplay)));

        if (nomatch) {
            sender.sendTl("userUnknown", user.getName());
        }

        ess.broadcastTl(null, u -> !u.isAuthorized("essence.ban.notify"), "playerBanned", senderDisplayName, user.getName(), banReason);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
