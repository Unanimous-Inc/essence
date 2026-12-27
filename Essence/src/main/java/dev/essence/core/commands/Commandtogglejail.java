package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.ISettings;
import dev.essence.core.User;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.EnumUtil;
import com.google.common.collect.Iterables;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.JailStatusChangeEvent;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.Statistic;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Commandtogglejail extends EssenceCommand {
    private static final Statistic PLAY_ONE_TICK = EnumUtil.getStatistic("PLAY_ONE_MINUTE", "PLAY_ONE_TICK");

    public Commandtogglejail() {
        super("togglejail");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        final User player = getPlayer(server, args, 0, true, true);

        if (!player.isJailed()) {
            if (!player.getBase().isOnline()) {
                if (sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.togglejail.offline")) {
                    sender.sendTl("mayNotJailOffline");
                    // Nobody was jailed, so nothing is delivered: the dispatcher's tail charges after the body
                    // returns, and a refusal must not cost the staffer a charge.
                    throw new NoChargeException();
                }
            }

            if (player.isAuthorized("essence.jail.exempt")) {
                sender.sendTl("mayNotJail");
                // Same refusal, same rule: the exempt target is not jailed, so the run is not paid for.
                throw new NoChargeException();
            }

            // A cell can only be picked for the sender when they named one, or when there is exactly one to pick: the
            // unnamed forms used to leave this block silently, so /togglejail with no cell on a server holding two of
            // them did nothing and said nothing, and the menu row that sends only a player looked broken rather than
            // refused. Both refusals name what the sender has to do about it.
            final String jailName;
            if (args.length > 1) {
                jailName = args[1];
            } else if (ess.getJails().getCount() == 0) {
                throw new TranslatableException("noJailsDefined");
            } else if (ess.getJails().getCount() == 1) {
                jailName = Iterables.get(ess.getJails().getList(), 0);
            } else {
                throw new TranslatableException("jailNameRequired", player.getName(), ess.getJails().getCount());
            }
            // Check if jail exists
            ess.getJails().getJail(jailName);

            final JailStatusChangeEvent event = new JailStatusChangeEvent(player, sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null, true);
            ess.getServer().getPluginManager().callEvent(event);

            if (!event.isCancelled()) {
                long displayTime = 0;
                long preTimeDiff = 0;
                if (args.length > 2) {
                    final String time = resolveDateArgument(getFinalArg(args, 2));
                    displayTime = DateUtil.parseDateDiff(time, true);
                    preTimeDiff = DateUtil.parseDateDiff(time, true, ess.getSettings().isJailOnlineTime());
                }
                final long timeDiff = preTimeDiff;
                final long finalDisplayTime = displayTime;
                final CompletableFuture<Boolean> future = getNewExceptionFuture(sender, commandLabel);
                future.thenAccept(success -> this.runOnPrimaryThread(() -> {
                    if (!success) {
                        sender.sendTl("jailTeleportFailed", player.getName(), jailName);
                        return;
                    }
                    // A sentence with no length named keeps whatever deadline the player was serving, which is what
                    // setting the two clocks only when args.length > 2 always did.
                    final long sentence = args.length > 2 ? timeDiff : player.getJailTimeout();
                    final long served = args.length > 2
                            // 50 MSPT (milliseconds per tick)
                            ? (ess.getSettings().isJailOnlineTime() ? ((player.getOffline().getStatistic(PLAY_ONE_TICK)) + (timeDiff / 50)) : 0)
                            : player.getOnlineJailedTime();
                    try {
                        player.setJailState(true, jailName, sentence, served);
                    } catch (final IllegalStateException refused) {
                        this.refuse(sender, player, refused);
                        return;
                    }
                    dev.essence.core.punishments.PunishmentRecorder.record((dev.essence.core.Essence) ess, sender,
                            dev.essence.core.punishments.PunishmentType.JAIL, player, jailName,
                            sentence > 0 ? sentence : 0L);
                    dev.essence.core.metrics.MetricsAccess.increment(ess, dev.essence.core.metrics.MetricsCatalog.MODERATION_PREFIX + "jail");
                    player.sendTl("userJailed");

                    final String tlKey;
                    final Object[] objects;
                    if (timeDiff > 0) {
                        tlKey = "jailNotifyJailedFor";
                        objects = new Object[]{player.getName(), DateUtil.formatDateDiff(finalDisplayTime), sender.getSender().getName()};
                        sender.sendTl("playerJailedFor", player.getName(), DateUtil.formatDateDiff(finalDisplayTime));
                    } else {
                        tlKey = "jailNotifyJailed";
                        objects = new Object[]{player.getName(), sender.getSender().getName(), sender.getSender().getName()};
                        sender.sendTl("playerJailed", player.getName());
                    }

                    ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral(tlKey, objects)));
                    ess.broadcastTl(null, "essence.jail.notify", tlKey, objects);
                }));
                if (player.getBase().isOnline()) {
                    ess.getJails().sendToJail(player, jailName, future);
                } else {
                    future.complete(true);
                }
            } else {
                sender.sendTl("cancelledByAPlugin");
            }
            return;
        }

        if (args.length >= 2 && player.isJailed() && !args[1].equalsIgnoreCase(player.getJail())) {
            sender.sendTl("jailAlreadyIncarcerated", player.getJail());
            return;
        }

        if (args.length >= 2 && player.isJailed() && args[1].equalsIgnoreCase(player.getJail())) {
            if (args.length < 3) {
                // Repeating the cell with no time asks nothing of the sentence: the player is already serving it
                // there. Parsing the absent argument as a date is what answered this with a date error.
                sender.sendTl("jailAlreadyIncarcerated", player.getJail());
                return;
            }

            final String time = resolveDateArgument(getFinalArg(args, 2));
            // The length of the sentence, in milliseconds, in both clock configurations: parseDateDiff starts its
            // calendar at now unless emptyEpoch is set, so the deadline form is only a length when the online clock
            // is off. The empty-epoch form is the same duration either way, and it is the one both numbers below
            // need.
            final long duration = DateUtil.parseDateDiff(time, true, true);
            // The sentence is extended, not replaced: the new deadline keeps whatever was left of the old one and
            // adds the time just named to it. The reply names that total rather than the extension, because the
            // number an admin wants back after paying for extra time is the one the prisoner now serves - and the
            // broadcast key already reads "extended to {1}", which only became true with a total passed to it.
            final long now = System.currentTimeMillis();
            final long onlineTicks = player.getOffline().getStatistic(PLAY_ONE_TICK);
            final long onlineBase = player.getOnlineJailedTime() > 0 ? player.getOnlineJailedTime() : onlineTicks;
            final boolean onlineClock = ess.getSettings().isJailOnlineTime();
            // What was left of the old sentence in the clock it is actually served on: a wall-clock deadline when the
            // online clock is off, a count of the ticks played inside the cell when it is on.
            final long remaining = onlineClock
                    ? Math.max(0L, (onlineBase - onlineTicks) * 50L)
                    : Math.max(0L, player.getJailTimeout() - now);
            final long sentenceTotal = remaining + duration;
            try {
                player.setJailState(true, player.getJail(), Math.max(now, player.getJailTimeout()) + duration,
                        onlineClock ? (onlineBase + (duration / 50)) : 0);
            } catch (final IllegalStateException refused) {
                this.refuse(sender, player, refused);
                return;
            }
            dev.essence.core.punishments.PunishmentRecorder.record((dev.essence.core.Essence) ess, sender,
                    dev.essence.core.punishments.PunishmentType.JAIL, player, player.getJail(),
                    Math.max(now, player.getJailTimeout()) + duration);
            // formatDateDiff reads its argument as an instant, so a length is rendered by putting it after now.
            final String total = DateUtil.formatDateDiff(now + sentenceTotal);
            sender.sendTl("jailSentenceExtended", total);

            final String tlKey = "jailNotifySentenceExtended";
            final Object[] objects = new Object[]{player.getName(), total, sender.getSender().getName()};
            ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral(tlKey, objects)));
            ess.broadcastTl(null, "essence.jail.notify", tlKey, objects);
            return;
        }

        if (args.length == 1 || (args.length == 2 && args[1].equalsIgnoreCase(player.getJail()))) {
            if (!player.isJailed()) {
                throw new NotEnoughArgumentsException();
            }

            final JailStatusChangeEvent event = new JailStatusChangeEvent(player, sender.isPlayer() ? ess.getUser(sender.getPlayer()) : null, false);
            ess.getServer().getPluginManager().callEvent(event);

            if (!event.isCancelled()) {
                try {
                    // A release clears the flag and the deadline and leaves the online clock where it found it: only
                    // those two say whether a sentence is being served.
                    player.setJailState(false, null, 0, player.getOnlineJailedTime());
                } catch (final IllegalStateException refused) {
                    this.refuse(sender, player, refused);
                    return;
                }
                player.sendTl("jailReleasedPlayerNotify");
                if (player.getBase().isOnline()) {
                    final CompletableFuture<Boolean> future = getNewTeleportFuture(player, sender, commandLabel);
                    future.thenAccept(success -> this.runOnPrimaryThread(() -> {
                        // The release is a fact whether or not the ride home happens: the moderator reads it first,
                        // then that the move they were not told about did not happen.
                        sender.sendTl("jailReleased", player.getName());
                        if (!success) {
                            sender.sendTl("teleportRefused");
                        }
                    }));
                    if (ess.getSettings().getTeleportWhenFreePolicy() == ISettings.TeleportWhenFreePolicy.BACK) {
                        player.getAsyncTeleport().back(future);
                        future.exceptionally(e -> {
                            final CompletableFuture<Boolean> fallback = new CompletableFuture<>();
                            fallback.whenComplete((success, failure) -> {
                                if (failure != null || !Boolean.TRUE.equals(success)) {
                                    ess.getLogger().log(Level.FINE, "The fallback respawn of " + player.getName() + " after their jail sentence did not happen", failure);
                                }
                            });
                            player.getAsyncTeleport().respawn(null, PlayerTeleportEvent.TeleportCause.PLUGIN, fallback);
                            sender.sendTl("jailReleased", player.getName());
                            return false;
                        });
                    } else if (ess.getSettings().getTeleportWhenFreePolicy() == ISettings.TeleportWhenFreePolicy.SPAWN) {
                        player.getAsyncTeleport().respawn(null, PlayerTeleportEvent.TeleportCause.PLUGIN, future);
                    } else {
                        // With teleport-when-freed off nobody moves, so no future above ever completes and the
                        // sender would never be told: a release is a release whether or not the plugin moves
                        // the player.
                        sender.sendTl("jailReleased", player.getName());
                    }
                    return;
                }
                sender.sendTl("jailReleased", player.getName());
            } else {
                sender.sendTl("cancelledByAPlugin");
            }
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2) {
            try {
                return new ArrayList<>(ess.getJails().getList());
            } catch (final Exception e) {
                return Collections.emptyList();
            }
        } else {
            return COMMON_DATE_DIFFS;
        }
    }

    /**
     * Runs a send from wherever the jail's teleport future completed. The future is finished in the continuation of
     * the chunk load or the teleport it started, and nothing in our code pins that continuation to the primary
     * thread: a send from there writes a player's connection from a worker. Running inline when the caller is
     * already on the primary thread keeps every existing ordering, so nothing moves a tick later in practice.
     *
     * @param send the work to run on the primary thread
     */
    private void runOnPrimaryThread(final Runnable send) {
        if (Bukkit.isPrimaryThread()) {
            send.run();
        } else {
            this.ess.getScheduler().runTask(this.ess, send);
        }
    }

    /**
     * Tells the sender that the sentence did not reach the player's file.
     *
     * <p>The jail state is written from a teleport's continuation, so the command cannot throw the refusal to its
     * caller: without a reply here an admin whose disk is full sees `/jail` do nothing at all.</p>
     *
     * @param sender who ran the command
     * @param player the player whose sentence could not be written
     * @param refused what the store refused with
     */
    private void refuse(final CommandSource sender, final User player, final IllegalStateException refused) {
        ess.getLogger().log(Level.WARNING, "Could not write the jail state of " + player.getName()
                + " to their data file, so no sentence was given: " + refused.getMessage(), refused);
        sender.sendTl("errorWithMessage", refused.getMessage());
    }

}
