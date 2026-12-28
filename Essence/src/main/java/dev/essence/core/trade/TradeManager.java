/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.trade;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Bukkit;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Owns the trade requests and the open trade windows. */
public final class TradeManager {

    private static final int DEFAULT_REQUEST_TIMEOUT_SECONDS = 30;

    private final Essence ess;
    private final Map<UUID, TradeSession> sessions = new HashMap<>();
    private final Map<UUID, Request> incoming = new LinkedHashMap<>();
    private final Map<UUID, UUID> outgoing = new HashMap<>();

    public TradeManager(final Essence ess) {
        this.ess = ess;
    }

    public TradeSession sessionOf(final HumanEntity player) {
        return player == null ? null : sessions.get(player.getUniqueId());
    }

    public boolean isTrading(final UUID id) {
        return sessions.containsKey(id);
    }

    /** The seconds a trade request stays pending before the target can no longer answer it. */
    public int requestTimeoutSeconds() {
        return Math.max(1, ((Settings) this.ess.getSettings())
                .getConfig().getInt("trade.request-timeout-seconds", DEFAULT_REQUEST_TIMEOUT_SECONDS));
    }

    public boolean hasOutgoingRequest(final UUID id) {
        return outgoing.containsKey(id);
    }

    public boolean hasIncomingRequest(final UUID id) {
        return incoming.containsKey(id);
    }

    /** Sends a trade request. Throws a TranslatableException when the request cannot be sent. */
    public void request(final Player from, final Player to) throws TranslatableException {
        if (from.getUniqueId().equals(to.getUniqueId())) {
            throw new TranslatableException("tradeSelf");
        }
        final User fromUser = ess.getUser(from);
        final User toUser = ess.getUser(to);
        if (toUser.isAuthorized("essence.trade.exempt")) {
            throw new TranslatableException("tradeExempt");
        }
        if (toUser.isIgnoredPlayer(fromUser)) {
            throw new TranslatableException("tradeIgnored");
        }
        if (sessions.containsKey(from.getUniqueId()) || sessions.containsKey(to.getUniqueId())) {
            throw new TranslatableException("tradeBusy");
        }

        final UUID previous = outgoing.get(from.getUniqueId());
        if (previous != null) {
            final Request held = incoming.get(previous);
            final boolean lapsed = held != null && held.expiresAt < System.currentTimeMillis();
            if (lapsed) {
                // A request that has run out is not pending: the target can no longer answer it, so asking again is a
                // new request rather than "already sent", and the dead one is dropped without a notice - the target is
                // about to be handed a fresh invitation in the same breath.
                incoming.remove(previous);
                outgoing.remove(from.getUniqueId());
            } else {
                if (previous.equals(to.getUniqueId())) {
                    throw new TranslatableException("tradeAlreadyPending");
                }
                // A new request replaces the one that was never answered, and the player it was sent to is told: the
                // invitation in their chat answers no command once the request behind it is gone.
                final Request abandoned = incoming.remove(previous);
                outgoing.remove(from.getUniqueId());
                if (abandoned != null) {
                    tellWithdrawn(abandoned.target, from.getName());
                }
            }
        }
        // Only one request waits on a player at a time; a newer one replaces the older, and the player whose request
        // it displaces is told rather than left waiting on one that no longer exists.
        final Request waiting = incoming.remove(to.getUniqueId());
        if (waiting != null) {
            outgoing.remove(waiting.requester);
            tellGone(waiting.requester, to.getName());
        }

        incoming.put(to.getUniqueId(), new Request(from.getUniqueId(), from.getName(), to.getUniqueId(),
                System.currentTimeMillis() + this.requestTimeoutSeconds() * 1000L));
        outgoing.put(from.getUniqueId(), to.getUniqueId());

        fromUser.sendTl("tradeRequestSent", toUser.getDisplayName());
        toUser.sendTl("tradeRequestReceived", fromUser.getDisplayName(), from.getName());
    }

    /** Opens a trade window for a request the player has received. */
    public void accept(final Player target, final String requesterName) throws TranslatableException {
        final Request request = incoming.get(target.getUniqueId());
        if (request == null) {
            throw new TranslatableException("tradeNoRequest");
        }
        if (requesterName != null && !request.requesterName.equalsIgnoreCase(requesterName)) {
            throw new TranslatableException("tradeNoRequestFrom", requesterName);
        }
        final Player requester = Bukkit.getPlayer(request.requester);
        if (requester == null || !requester.isOnline()) {
            forget(request);
            throw new TranslatableException("tradeNoRequest");
        }
        if (request.expiresAt < System.currentTimeMillis()) {
            forget(request);
            ess.getUser(requester).sendTl("tradeRequestExpired", ess.getUser(target).getDisplayName());
            throw new TranslatableException("tradeRequestExpiredOther", request.requesterName);
        }
        if (sessions.containsKey(target.getUniqueId()) || sessions.containsKey(requester.getUniqueId())) {
            throw new TranslatableException("tradeBusy");
        }

        incoming.remove(target.getUniqueId());
        outgoing.remove(request.requester);

        final TradeSession session = new TradeSession(requester, target);
        sessions.put(requester.getUniqueId(), session);
        sessions.put(target.getUniqueId(), session);
        session.open();

        ess.getUser(requester).sendTl("tradeAccepted", ess.getUser(target).getDisplayName());
        ess.getUser(target).sendTl("tradeAccepted", ess.getUser(requester).getDisplayName());
    }

    /** Declines a request the player has received. */
    public void deny(final Player target, final String requesterName) throws TranslatableException {
        final Request request = incoming.get(target.getUniqueId());
        if (request == null) {
            throw new TranslatableException("tradeNoRequest");
        }
        if (requesterName != null && !request.requesterName.equalsIgnoreCase(requesterName)) {
            throw new TranslatableException("tradeNoRequestFrom", requesterName);
        }
        final boolean lapsed = request.expiresAt < System.currentTimeMillis();
        forget(request);
        if (lapsed) {
            // A request nobody can accept any more is not a refusal: answering it as one reports a decision neither
            // player made, and the requester reads a decline of a request that had already run out.
            final Player requester = Bukkit.getPlayer(request.requester);
            if (requester != null && requester.isOnline()) {
                ess.getUser(requester).sendTl("tradeRequestExpired", ess.getUser(target).getDisplayName());
            }
            throw new TranslatableException("tradeRequestExpiredOther", request.requesterName);
        }

        ess.getUser(target).sendTl("tradeDeniedOther", request.requesterName);
        final Player requester = Bukkit.getPlayer(request.requester);
        if (requester != null) {
            ess.getUser(requester).sendTl("tradeDenied", ess.getUser(target).getDisplayName());
        }
    }

    /** Withdraws the request the player sent. */
    public void cancel(final Player requester) throws TranslatableException {
        final UUID targetId = outgoing.get(requester.getUniqueId());
        if (targetId == null) {
            throw new TranslatableException("tradeNoRequest");
        }
        final Request held = incoming.get(targetId);
        if (held != null && held.expiresAt < System.currentTimeMillis()) {
            // Nothing to call off: the request ran out before the sender withdrew it, so only the sender is told and
            // in the words that are true for them. The target was never waiting on a decision to be made.
            forget(held);
            ess.getUser(requester).sendTl("tradeRequestExpired", ess.getUser(targetId).getDisplayName());
            return;
        }
        outgoing.remove(requester.getUniqueId());
        incoming.remove(targetId);

        ess.getUser(requester).sendTl("tradeCancelled");
        final Player target = Bukkit.getPlayer(targetId);
        if (target != null) {
            ess.getUser(target).sendTl("tradeCancelledOther", ess.getUser(requester).getDisplayName());
        }
    }

    /** Records a confirmation, and completes the trade once both sides have confirmed. */
    public void confirm(final TradeSession session, final Player player) {
        if (session.isFinished() || session.isConfirmed(player)) {
            return;
        }
        session.setConfirmed(player, true);
        session.refreshButtons();
        if (session.bothConfirmed()) {
            complete(session);
        }
    }

    /** Any change to an offer invalidates both confirmations. */
    public void touch(final TradeSession session) {
        if (!session.isFinished() && session.resetConfirmations()) {
            session.refreshButtons();
        }
    }

    /** Ends a trade without exchanging anything and gives every item back to its owner. */
    public void abort(final TradeSession session, final Player by) {
        if (session.isFinished()) {
            return;
        }
        end(session);
        give(session.getFirst(), session.takeOffer(true));
        give(session.getSecond(), session.takeOffer(false));
        session.close();

        if (by != null) {
            ess.getUser(by).sendTl("tradeCancelled");
            final Player other = session.other(by);
            if (other != null && other.isOnline()) {
                ess.getUser(other).sendTl("tradeCancelledOther", ess.getUser(by).getDisplayName());
            }
        }
    }

    /**
     * Ends every open trade and hands each side its offer back.
     *
     * <p>A trade's items live in the shared window rather than in a player's inventory, so a shutdown that only
     * closed the window destroyed them: by the time the server closes the view, the listener is unregistered and the
     * close that follows finds no session to return anything from. Called from the shutdown before the online users
     * are, so the items land in an inventory that still exists.</p>
     */
    public void abortAll() {
        // Every live session has both participants online here: TradeListener#onQuit aborts the session on quit and on
        // kick. If a session could ever outlive a logout, give() would write into a detached inventory and could NPE
        // on a null world.
        // The map holds each session twice, once per player, and end() removes both entries: iterate a copy, or the
        // next trade is never reached.
        for (final TradeSession session : new ArrayList<>(this.sessions.values())) {
            this.abortNeutral(session);
        }
    }

    /**
     * Ends a trade that nothing completed, telling both sides in the same words.
     *
     * <p>The two ways a trade ends with neither player choosing it: the shutdown, and a click another plugin refused.
     * Neither player cancelled anything, so neither is named - {@code tradeCancelledOther} would put a decision in
     * someone's hands that they never made.</p>
     *
     * @param session the trade to end; a finished one is left alone
     */
    public void abortNeutral(final TradeSession session) {
        if (session.isFinished()) {
            return;
        }
        this.abort(session, null);
        this.ess.getUser(session.getFirst()).sendTl("tradeCancelled");
        this.ess.getUser(session.getSecond()).sendTl("tradeCancelled");
    }

    /**
     * Drops the requests a departing player is part of, telling the player left on the other end.
     *
     * <p>Their chat still holds the request - an invitation to answer it, or the confirmation that it was sent - and
     * nothing about the player leaving removes that line, so the command they were told to type would answer that
     * there is no request at all.</p>
     *
     * @param player the player whose requests are dropped
     */
    public void forget(final Player player) {
        final Request waiting = incoming.get(player.getUniqueId());
        if (waiting != null) {
            tellGone(waiting.requester, player.getName());
        }
        final UUID target = outgoing.get(player.getUniqueId());
        if (target != null) {
            tellWithdrawn(target, player.getName());
        }
        this.forget(player.getUniqueId());
    }

    /** Drops anything that still refers to a player who left. */
    public void forget(final UUID id) {
        final Request waiting = incoming.remove(id);
        if (waiting != null) {
            outgoing.remove(waiting.requester);
        }
        final UUID target = outgoing.remove(id);
        if (target != null) {
            incoming.remove(target);
        }
    }

    private void complete(final TradeSession session) {
        end(session);
        final List<ItemStack> firstOffer = session.takeOffer(true);
        final List<ItemStack> secondOffer = session.takeOffer(false);
        give(session.getSecond(), firstOffer);
        give(session.getFirst(), secondOffer);
        session.close();
        MetricsAccess.increment(ess, MetricsCatalog.KEY_TRADES_COMPLETED);

        ess.getUser(session.getFirst()).sendTl("tradeCompleted", ess.getUser(session.getSecond()).getDisplayName());
        ess.getUser(session.getSecond()).sendTl("tradeCompleted", ess.getUser(session.getFirst()).getDisplayName());
    }

    private void end(final TradeSession session) {
        session.finish();
        sessions.remove(session.getFirst().getUniqueId());
        sessions.remove(session.getSecond().getUniqueId());
    }

    private void forget(final Request request) {
        incoming.remove(request.target);
        outgoing.remove(request.requester);
    }

    /** Tells a player holding an invitation to a request that the request is gone. */
    private void tellWithdrawn(final UUID invited, final String requesterName) {
        final Player player = Bukkit.getPlayer(invited);
        if (player != null && player.isOnline()) {
            ess.getUser(player).sendTl("tradeRequestWithdrawn", requesterName);
        }
    }

    /** Tells the player who sent a request that it is gone. */
    private void tellGone(final UUID requester, final String targetName) {
        final Player player = Bukkit.getPlayer(requester);
        if (player != null && player.isOnline()) {
            ess.getUser(player).sendTl("tradeRequestWithdrawnOther", targetName);
        }
    }

    private void give(final Player player, final List<ItemStack> items) {
        for (final ItemStack item : items) {
            final Map<Integer, ItemStack> leftover = player.getInventory().addItem(item);
            for (final ItemStack dropped : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), dropped);
            }
        }
    }

    private static final class Request {
        private final UUID requester;
        private final String requesterName;
        private final UUID target;
        private final long expiresAt;

        private Request(final UUID requester, final String requesterName, final UUID target, final long expiresAt) {
            this.requester = requester;
            this.requesterName = requesterName;
            this.target = target;
            this.expiresAt = expiresAt;
        }
    }
}
