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
package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.User;
import dev.essence.core.tickets.Tickets;
import dev.essence.core.utils.DurationFormat;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;
import java.util.List;
import java.util.Locale;

/** Opens, lists, claims, replies to and closes staff help tickets. */
public class Commandticket extends EssenceCommand {

    private static final String VIEW_ALL = "essence.tickets.view";
    private static final String CREATE_NODE = "essence.tickets.create";
    private static final String CLAIM_NODE = "essence.tickets.claim";
    private static final String REPLY_NODE = "essence.tickets.reply";
    private static final String CLOSE_NODE = "essence.tickets.close";

    public Commandticket() {
        super("ticket");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel,
                       final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }
        final Tickets tickets = ((Essence) this.ess).getTickets();
        final String action = args[0].toLowerCase(Locale.ENGLISH);
        if ("create".equals(action)) {
            this.create(sender, tickets, args);
        } else if ("list".equals(action)) {
            this.list(sender, tickets);
        } else if ("info".equals(action)) {
            this.info(sender, tickets, args);
        } else if ("claim".equals(action)) {
            this.claim(sender, tickets, args);
        } else if ("reply".equals(action)) {
            this.reply(sender, tickets, args);
        } else if ("close".equals(action)) {
            this.close(sender, tickets, args);
        } else {
            throw new TranslatableException("ticketUnknownAction", args[0]);
        }
    }

    private void create(final CommandSource sender, final Tickets tickets, final String[] args) throws Exception {
        if (!sender.isAuthorized(CREATE_NODE)) {
            throw new TranslatableException("noPerm", CREATE_NODE);
        }
        if (!sender.isPlayer()) {
            throw new TranslatableException("consoleCannotUseCommand");
        }
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final String message = getFinalArg(args, 1).trim();
        if (message.isEmpty()) {
            throw new TranslatableException("ticketsEmpty");
        }
        final int maxLength = tickets.maxMessageLength();
        if (message.length() > maxLength) {
            throw new TranslatableException("ticketsTooLong", String.valueOf(maxLength));
        }
        final User creator = this.ess.getUser(sender.getPlayer());
        final long remaining = tickets.cooldownRemaining(creator.getBase().getUniqueId());
        if (remaining > 0L) {
            throw new TranslatableException("ticketsCooldown", DurationFormat.format(remaining));
        }
        final Tickets.Ticket filed;
        try {
            filed = tickets.submit(creator.getBase().getUniqueId(), creator.getName(), message);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("tickets.yml refused a ticket from " + creator.getName() + ": "
                    + refused.getMessage());
            throw new TranslatableException("ticketsNotSaved");
        }
        sender.sendTl("ticketsCreated", String.valueOf(filed.getId()));
    }

    private void list(final CommandSource sender, final Tickets tickets) throws Exception {
        final List<Tickets.Status> allowed = visibleStatuses(sender);
        if (allowed.isEmpty()) {
            throw new TranslatableException("noPerm", VIEW_ALL);
        }
        final List<Tickets.Ticket> visible = tickets.visible(allowed);
        if (visible.isEmpty()) {
            sender.sendTl("ticketsNone");
            return;
        }
        sender.sendTl("ticketsListHeader", String.valueOf(visible.size()));
        for (final Tickets.Ticket ticket : visible) {
            sender.sendTl("ticketsListEntry", String.valueOf(ticket.getId()), ticket.getCreatorName(),
                    ticket.getStatus().id(), ticket.getMessage());
        }
    }

    private void info(final CommandSource sender, final Tickets tickets, final String[] args) throws Exception {
        final Tickets.Ticket ticket = ticket(tickets, args);
        final boolean creator = sender.isPlayer()
                && sender.getPlayer().getUniqueId().equals(ticket.getCreator());
        if (!creator && !visibleStatuses(sender).contains(ticket.getStatus())) {
            throw new TranslatableException("ticketsUnknown", args[1]);
        }
        sender.sendTl("ticketsInfoHeader", String.valueOf(ticket.getId()), ticket.getCreatorName(),
                ticket.getStatus().id());
        sender.sendTl("ticketsInfoMessage", ticket.getMessage());
        if (!ticket.getHandler().isEmpty()) {
            sender.sendTl("ticketsInfoHandler", ticket.getHandler());
        }
        for (final Tickets.Reply reply : ticket.getReplies()) {
            sender.sendTl("ticketsInfoReply", reply.getAuthorName(), reply.getMessage());
        }
    }

    private void claim(final CommandSource sender, final Tickets tickets, final String[] args) throws Exception {
        if (!sender.isAuthorized(CLAIM_NODE)) {
            throw new TranslatableException("noPerm", CLAIM_NODE);
        }
        final Tickets.Ticket ticket = visibleTicket(tickets, sender, args);
        if (ticket.getStatus() == Tickets.Status.CLOSED) {
            throw new TranslatableException("ticketsAlreadyClosed", String.valueOf(ticket.getId()));
        }
        if (ticket.getStatus() == Tickets.Status.CLAIMED && !sender.getSender().getName().equalsIgnoreCase(ticket.getHandler())) {
            throw new TranslatableException("ticketsAlreadyClaimed", String.valueOf(ticket.getId()),
                    ticket.getHandler());
        }
        final Tickets.Ticket claimed;
        try {
            claimed = tickets.claim(ticket.getId(), sender.getSender().getName());
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("tickets.yml refused the claim of ticket " + ticket.getId() + ": "
                    + refused.getMessage());
            throw new TranslatableException("ticketsNotSaved");
        }
        sender.sendTl("ticketsClaimed", String.valueOf(claimed.getId()));
    }

    private void reply(final CommandSource sender, final Tickets tickets, final String[] args) throws Exception {
        if (!sender.isAuthorized(REPLY_NODE)) {
            throw new TranslatableException("noPerm", REPLY_NODE);
        }
        if (args.length < 3) {
            throw new NotEnoughArgumentsException();
        }
        final Tickets.Ticket ticket = visibleTicket(tickets, sender, args);
        if (ticket.getStatus() == Tickets.Status.CLOSED) {
            throw new TranslatableException("ticketsAlreadyClosed", String.valueOf(ticket.getId()));
        }
        final String message = getFinalArg(args, 2).trim();
        if (message.isEmpty()) {
            throw new TranslatableException("ticketsEmpty");
        }
        final Tickets.Ticket replied;
        try {
            replied = tickets.reply(ticket.getId(), sender.getPlayer() == null ? new java.util.UUID(0L, 0L)
                    : sender.getPlayer().getUniqueId(), sender.getSender().getName(), message);
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("tickets.yml refused the reply on ticket " + ticket.getId() + ": "
                    + refused.getMessage());
            throw new TranslatableException("ticketsNotSaved");
        }
        sender.sendTl("ticketsReplied", String.valueOf(replied.getId()));
    }

    private void close(final CommandSource sender, final Tickets tickets, final String[] args) throws Exception {
        if (!sender.isAuthorized(CLOSE_NODE)) {
            throw new TranslatableException("noPerm", CLOSE_NODE);
        }
        final Tickets.Ticket ticket = visibleTicket(tickets, sender, args);
        if (ticket.getStatus() == Tickets.Status.CLOSED) {
            throw new TranslatableException("ticketsAlreadyClosed", String.valueOf(ticket.getId()));
        }
        final Tickets.Ticket closed;
        try {
            closed = tickets.close(ticket.getId(), sender.getSender().getName());
        } catch (final IllegalStateException refused) {
            Essence.getWrappedLogger().severe("tickets.yml refused the close of ticket " + ticket.getId() + ": "
                    + refused.getMessage());
            throw new TranslatableException("ticketsNotSaved");
        }
        sender.sendTl("ticketsClosed", String.valueOf(closed.getId()));
    }

    /** The ticket an id argument names, or a refusal naming the id that matched nothing. */
    private static Tickets.Ticket ticket(final Tickets tickets, final String[] args) throws Exception {
        if (args.length < 2) {
            throw new NotEnoughArgumentsException();
        }
        final int id;
        try {
            id = Integer.parseInt(args[1]);
        } catch (final NumberFormatException notANumber) {
            throw new TranslatableException("ticketsUnknown", args[1]);
        }
        final Tickets.Ticket ticket = tickets.get(id);
        if (ticket == null) {
            throw new TranslatableException("ticketsUnknown", args[1]);
        }
        return ticket;
    }

    /**
     * The ticket an id argument names when it stands in a status the sender may see; a ticket outside that set is
     * refused exactly like an id that matched nothing, so the queue never confirms one it will not show.
     */
    private static Tickets.Ticket visibleTicket(final Tickets tickets, final CommandSource sender, final String[] args)
            throws Exception {
        final Tickets.Ticket ticket = ticket(tickets, args);
        if (!visibleStatuses(sender).contains(ticket.getStatus())) {
            throw new TranslatableException("ticketsUnknown", args[1]);
        }
        return ticket;
    }

    /** The statuses a staff member may see: every status with {@code essence.tickets.view}, else one per node. */
    private static List<Tickets.Status> visibleStatuses(final CommandSource sender) {
        final List<Tickets.Status> allowed = new ArrayList<>();
        if (sender.isAuthorized(VIEW_ALL)) {
            for (final Tickets.Status status : Tickets.Status.values()) {
                allowed.add(status);
            }
            return allowed;
        }
        for (final Tickets.Status status : Tickets.Status.values()) {
            if (sender.isAuthorized(VIEW_ALL + "." + status.id())) {
                allowed.add(status);
            }
        }
        return allowed;
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender,
                                                 final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> actions = new ArrayList<>();
            if (sender.isAuthorized(CREATE_NODE)) {
                actions.add("create");
            }
            final boolean viewer = !visibleStatuses(sender).isEmpty();
            if (viewer) {
                actions.add("list");
            }
            if (viewer || !ownTicketIds(sender).isEmpty()) {
                actions.add("info");
            }
            if (sender.isAuthorized(CLAIM_NODE)) {
                actions.add("claim");
            }
            if (sender.isAuthorized(REPLY_NODE)) {
                actions.add("reply");
            }
            if (sender.isAuthorized(CLOSE_NODE)) {
                actions.add("close");
            }
            return actions;
        }
        if (args.length == 2 && mayListTicketIds(sender, args[0])) {
            final Tickets tickets = ((Essence) this.ess).getTickets();
            final List<String> ids = new ArrayList<>();
            for (final Tickets.Ticket ticket : tickets.visible(visibleStatuses(sender))) {
                ids.add(String.valueOf(ticket.getId()));
            }
            if ("info".equalsIgnoreCase(args[0])) {
                for (final String id : ownTicketIds(sender)) {
                    if (!ids.contains(id)) {
                        ids.add(id);
                    }
                }
            }
            return ids;
        }
        return Collections.emptyList();
    }

    /**
     * The ids of the tickets the sender filed, which {@code /ticket info} lets its creator read even without a view
     * node, so completion offers them to that creator as well as to staff.
     */
    private List<String> ownTicketIds(final CommandSource sender) {
        final List<String> owned = new ArrayList<>();
        if (!sender.isPlayer() || sender.getPlayer() == null) {
            return owned;
        }
        final UUID viewer = sender.getPlayer().getUniqueId();
        for (final Tickets.Ticket ticket : ((Essence) this.ess).getTickets().all()) {
            if (ticket.getCreator().equals(viewer)) {
                owned.add(String.valueOf(ticket.getId()));
            }
        }
        return owned;
    }

    /**
     * Whether the sender's node admits the id-taking subcommand, so a ticket id is offered only where its run accepts
     * one rather than to a viewer the subcommand would refuse.
     */
    private static boolean mayListTicketIds(final CommandSource sender, final String action) {
        if ("info".equalsIgnoreCase(action)) {
            return true;
        }
        if ("claim".equalsIgnoreCase(action)) {
            return sender.isAuthorized(CLAIM_NODE);
        }
        if ("reply".equalsIgnoreCase(action)) {
            return sender.isAuthorized(REPLY_NODE);
        }
        return "close".equalsIgnoreCase(action) && sender.isAuthorized(CLOSE_NODE);
    }
}
