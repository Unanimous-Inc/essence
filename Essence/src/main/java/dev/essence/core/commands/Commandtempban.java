package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.BanList;
import org.bukkit.Server;

import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandtempban extends EssenceCommand {
    public Commandtempban() {
        super("tempban");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final User user = getPlayer(server, args, 0, true, true);
        if (!user.getBase().isOnline() && sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.tempban.offline")) {
            sender.sendTl("tempbanExemptOffline");
            throw new NoChargeException();
        } else if (user.isAuthorized("essence.tempban.exempt") && sender.isPlayer()) {
            sender.sendTl("tempbanExempt");
            throw new NoChargeException();
        }
        final String time = getFinalArg(args, 1);
        final long banTimestamp = DateUtil.parseDateDiff(resolveDateArgument(time), true);
        String banReason = FormatUtil.replaceFormat(DateUtil.removeTimePattern(time));

        final long maxBanLength = ess.getSettings().getMaxTempban() * 1000;
        if (maxBanLength > 0 && ((banTimestamp - GregorianCalendar.getInstance().getTimeInMillis()) > maxBanLength) && sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.tempban.unlimited")) {
            sender.sendTl("oversizedTempban");
            throw new NoChargeException();
        }

        if (banReason.length() < 2) {
            banReason = tlLiteral("defaultBanReason");
        }

        final String senderName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.NAME;
        final String senderDisplayName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.displayName();
        ess.getServer().getBanList(BanList.Type.NAME).addBan(user.getName(), banReason, new Date(banTimestamp), senderName);
        dev.essence.core.punishments.PunishmentRecorder.record((dev.essence.core.Essence) ess, sender,
                dev.essence.core.punishments.PunishmentType.TEMP_BAN, user, banReason, banTimestamp);
        final String expiry = DateUtil.formatDateDiff(banTimestamp);

        final String banDisplay = user.playerTl("tempBanned", expiry, senderDisplayName, banReason);
        user.getBase().kickPlayer(ess.getAdventureFacet().miniToLegacy(banDisplay));

        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("playerTempBanned", senderDisplayName, user.getName(), expiry, banReason)));
        ess.broadcastTl((IUser) null, "essence.ban.notify", "playerTempBanned", senderDisplayName, user.getName(), expiry, banReason);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            // Note: following args are both date diffs _and_ messages; ideally we'd mix with the vanilla handler
            return COMMON_DATE_DIFFS;
        }
    }
}
