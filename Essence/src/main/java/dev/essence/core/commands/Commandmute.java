package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.OfflinePlayerStub;
import dev.essence.core.User;
import dev.essence.core.utils.DateUtil;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.MuteStatusChangeEvent;
import org.bukkit.Server;

import java.util.GregorianCalendar;
import java.util.List;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandmute extends EssenceCommand {
    public Commandmute() {
        super("mute");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        final boolean isUnmute = commandLabel.toLowerCase(java.util.Locale.ENGLISH).contains("unmute");
        boolean nomatch = false;
        if (args.length < 1) {
            throw new NotEnoughArgumentsException();
        }
        User user;
        try {
            user = getPlayer(server, args, 0, true, true);
        } catch (final PlayerNotFoundException e) {
            // A name the plugin does not know is not an account: the stub was silenced and saved, so the sender read
            // "has never joined this server" and "muted" together and the store kept a mute against a UUID derived
            // from a name nobody ever played under. /unban refuses this class the same way.
            if (!ess.getServer().getOfflinePlayer(args[0]).hasPlayedBefore()) {
                throw new TranslatableException("playerNeverOnServer", args[0]);
            }
            nomatch = true;
            user = ess.getUser(new OfflinePlayerStub(args[0], ess.getServer()));
        }

        if (isUnmute && !user.getMuted()) {
            sender.sendTl("playerNotMuted", user.getDisplayName());
            return;
        }

        if (!user.getBase().isOnline() && sender.isPlayer()) {
            if (!sender.isAuthorized("essence.mute.offline")) {
                throw new TranslatableException("muteExemptOffline");
            }
        } else if (!isUnmute && user.isAuthorized("essence.mute.exempt")) {
            throw new TranslatableException("muteExempt");
        }

        long muteTimestamp = 0;
        final String time;
        String muteReason = null;

        if (!isUnmute && args.length > 1) {
            time = args[1];
            try {
                muteTimestamp = DateUtil.parseDateDiff(time, true);
                muteReason = getFinalArg(args, 2);
            } catch (final Exception e) {
                muteReason = getFinalArg(args, 1);
            }
            final long maxMuteLength = ess.getSettings().getMaxMute() * 1000;
            if (maxMuteLength > 0 && ((muteTimestamp - GregorianCalendar.getInstance().getTimeInMillis()) > maxMuteLength) && sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.mute.unlimited")) {
                sender.sendTl("oversizedMute");
                throw new NoChargeException();
            }
        }

        final boolean willMute = !isUnmute && ((args.length > 1) || !user.getMuted());
        final User controller = sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null;
        final MuteStatusChangeEvent event = new MuteStatusChangeEvent(user, controller, willMute, muteTimestamp, muteReason);
        ess.getServer().getPluginManager().callEvent(event);

        if (!event.isCancelled()) {
            final boolean muted;
            final String reason;
            if (muteReason != null) {
                reason = muteReason.isEmpty() ? null : muteReason;
                muted = true;
            } else {
                muted = !user.getMuted();
                reason = muted ? user.getMuteReason() : null;
            }
            try {
                // One write for the flag, the reason and the deadline: three queued writes let a refused file keep a
                // silence with no deadline that ever ends it, or drop one the moderator was told about.
                user.setMuteState(muted, reason, muteTimestamp);
            } catch (final IllegalStateException refused) {
                ess.getLogger().log(Level.WARNING, "Could not write the mute of " + user.getName()
                        + " to their data file, so they were not silenced: " + refused.getMessage(), refused);
                throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
            }
            if (muted && !isUnmute) {
                dev.essence.core.metrics.MetricsAccess.increment(ess, dev.essence.core.metrics.MetricsCatalog.MODERATION_PREFIX + "mute");
                dev.essence.core.punishments.PunishmentRecorder.record((dev.essence.core.Essence) ess, sender,
                        muteTimestamp > 0 ? dev.essence.core.punishments.PunishmentType.TEMP_MUTE
                                : dev.essence.core.punishments.PunishmentType.MUTE,
                        user, reason, muteTimestamp);
            }
            final String muteTime = DateUtil.formatDateDiff(muteTimestamp);

            if (nomatch) {
                sender.sendTl("userUnknown", user.getName());
            }

            if (muted) {
                if (muteTimestamp > 0) {
                    if (!user.hasMuteReason()) {
                        sender.sendTl("mutedPlayerFor", user.getDisplayName(), muteTime);
                        user.sendTl("playerMutedFor", muteTime);
                    } else {
                        sender.sendTl("mutedPlayerForReason", user.getDisplayName(), muteTime, user.getMuteReason());
                        user.sendTl("playerMutedForReason", muteTime, user.getMuteReason());
                    }
                } else {
                    if (!user.hasMuteReason()) {
                        sender.sendTl("mutedPlayer", user.getDisplayName());
                        user.sendTl("playerMuted");
                    } else {
                        sender.sendTl("mutedPlayerReason", user.getDisplayName(), user.getMuteReason());
                        user.sendTl("playerMutedReason", user.getMuteReason());
                    }
                }

                final String tlKey;
                final Object[] objects;
                if (user.hasMuteReason()) {
                    if (muteTimestamp > 0) {
                        tlKey = "muteNotifyForReason";
                        objects = new Object[]{sender.getSender().getName(), user.getName(), muteTime, user.getMuteReason()};
                    } else {
                        tlKey = "muteNotifyReason";
                        objects = new Object[]{sender.getSender().getName(), user.getName(), user.getMuteReason()};
                    }
                } else {
                    tlKey = muteTimestamp > 0 ? "muteNotifyFor" : "muteNotify";
                    objects = new Object[]{sender.getSender().getName(), user.getName(), muteTime};
                }

                ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral(tlKey, objects)));
                ess.broadcastTl(null, "essence.mute.notify", tlKey, objects);
            } else {
                sender.sendTl("unmutedPlayer", user.getDisplayName());
                user.sendTl("playerUnmuted");
                ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("unmuteNotify", sender.getSender().getName(), user.getName())));
                ess.broadcastTl(null, "essence.mute.notify", "unmuteNotify", new Object[]{sender.getSender().getName(), user.getName()});
            }
        } else {
            sender.sendTl("cancelledByAPlugin");
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            return COMMON_DATE_DIFFS; // Date diff can span multiple words
        }
    }
}
