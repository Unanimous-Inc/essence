package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.User;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.events.UserKickEvent;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandkick extends EssenceCommand {
    public Commandkick() {
        super("kick");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }

        final User target = getPlayer(server, args, 0, true, false);
        final User user = sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null;

        if (user != null) {
            if (target.isHidden(sender.getPlayer()) && !user.canInteractVanished() && target.isHiddenFrom(sender.getPlayer())) {
                throw new PlayerNotFoundException();
            }

            if (target.isAuthorized("essence.kick.exempt")) {
                throw new TranslatableException("kickExempt");
            }
        }

        String kickReason = args.length > 1 ? getFinalArg(args, 1) : ess.getAdventureFacet().miniToLegacy(tlLiteral("kickDefault"));
        kickReason = FormatUtil.replaceFormat(kickReason.replace("\\n", "\n").replace("|", "\n"));

        final UserKickEvent event = new UserKickEvent(target, user, kickReason);
        ess.getServer().getPluginManager().callEvent(event);

        if (event.isCancelled()) {
            sender.sendTl("cancelledByAPlugin");
            return;
        }

        kickReason = event.getReason();
        target.getBase().kickPlayer(kickReason);
        dev.essence.core.punishments.PunishmentRecorder.record((dev.essence.core.Essence) ess, sender,
                dev.essence.core.punishments.PunishmentType.KICK, target, kickReason, 0L);
        dev.essence.core.metrics.MetricsAccess.increment(ess, dev.essence.core.metrics.MetricsCatalog.MODERATION_PREFIX + "kick");
        final String senderDisplayName = sender.isPlayer() ? sender.getPlayer().getDisplayName() : Console.displayName();

        final String tlKey = "playerKicked";
        final Object[] objects = {senderDisplayName, target.getName(), kickReason};
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral(tlKey, objects)));
        ess.broadcastTl(null, "essence.kick.notify", tlKey, objects);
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
