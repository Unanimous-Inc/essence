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
package dev.essence.core.tickets;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import dev.essence.core.config.ConfigCandidateException;
import dev.essence.core.config.ConfigurateUtil;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.config.reload.ChangeCounts;
import dev.essence.core.config.reload.ConfigDiff;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * The staff ticket store: every {@code /ticket create} and what staff did with it, kept in {@code tickets.yml}.
 *
 * <p>A ticket is written before it is served, so a ticket a staff member is shown always exists on disk. A refused
 * write puts the root node back and throws, and the caller tells the player the ticket was not filed: a ticket that
 * only lives in memory would vanish on the next restart and leave the player believing staff had been asked.</p>
 *
 * <p>The snapshot is published with one assignment, so a reader that took the previous one never sees a half-updated
 * queue.</p>
 */
public final class Tickets implements IConf {

    public static final String FILE_NAME = "tickets.yml";
    public static final int DEFAULT_COOLDOWN_SECONDS = 60;
    public static final int DEFAULT_MAX_MESSAGE_LENGTH = 200;

    private final Essence ess;
    private final EssenceConfiguration config;
    /** The tickets being served. A reload builds a whole new set and publishes it with one assignment. */
    private volatile Snapshot snapshot = Snapshot.empty();
    /** Serialises the copy-on-write updates, so two tickets filed at once cannot share an id. */
    private final Object writeLock = new Object();

    /**
     * Loads the store from {@code tickets.yml} in the plugin data folder.
     *
     * @param ess the plugin
     */
    public Tickets(final Essence ess) {
        this.ess = ess;
        this.config = new EssenceConfiguration(new File(ess.getDataFolder(), FILE_NAME), "/" + FILE_NAME);
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        this.config.load();
        this.snapshot = build(this.config.getRootNode());
    }

    /**
     * Parses {@code tickets.yml} into a candidate without touching the queue the plugin is serving.
     *
     * @return the candidate
     * @throws ConfigCandidateException when the file does not parse, naming file, line and expectation
     */
    public Candidate readCandidate() throws ConfigCandidateException {
        final CommentedConfigurationNode root = this.config.readCandidateOrEmpty();
        return new Candidate(root, build(root));
    }

    /**
     * Makes a candidate this store already parsed the queue the plugin serves, with one assignment so a reader that
     * took the previous set never sees a half-built one.
     *
     * @param candidate what {@link #readCandidate()} returned
     * @return how many values the candidate changed
     */
    public ChangeCounts applyCandidate(final Candidate candidate) {
        final ChangeCounts counts = ConfigDiff.between(this.config.getRootNode(), candidate.root);
        this.config.swap(candidate.root);
        this.snapshot = candidate.snapshot;
        return counts;
    }

    /**
     * The live configuration tree this store serves, for the read-only config browser.
     *
     * @return the configuration
     */
    public EssenceConfiguration getConfig() {
        return this.config;
    }

    private static Snapshot build(final CommentedConfigurationNode root) {
        final Map<Integer, Ticket> parsed = new LinkedHashMap<>();
        final CommentedConfigurationNode section = root.node("tickets");
        int highest = 0;
        for (final String key : ConfigurateUtil.getKeys(section)) {
            final int id;
            try {
                id = Integer.parseInt(key);
            } catch (final NumberFormatException notANumber) {
                Essence.getWrappedLogger().warning("tickets.yml: '" + key + "' is not a ticket id; that entry is ignored");
                continue;
            }
            final CommentedConfigurationNode node = section.node(key);
            final List<Reply> replies = new ArrayList<>();
            final CommentedConfigurationNode replySection = node.node("replies");
            for (final String replyKey : ConfigurateUtil.getKeys(replySection)) {
                final CommentedConfigurationNode replyNode = replySection.node(replyKey);
                replies.add(new Reply(uuidOf(replyNode.node("author").getString("")),
                        text(replyNode.node("author-name").getString("")),
                        text(replyNode.node("message").getString("")),
                        Math.max(0L, replyNode.node("at").getLong(0L))));
            }
            parsed.put(Integer.valueOf(id), new Ticket(id, uuidOf(node.node("creator").getString("")),
                    text(node.node("creator-name").getString("")), text(node.node("message").getString("")),
                    Status.of(node.node("status").getString("open")),
                    text(node.node("handler").getString("")), Math.max(0L, node.node("created").getLong(0L)),
                    Math.max(0L, node.node("closed-at").getLong(0L)),
                    Collections.unmodifiableList(replies)));
            highest = Math.max(highest, id);
        }
        final int nextId = Math.max(highest + 1, Math.max(1, root.node("next-id").getInt(1)));
        return new Snapshot(Collections.unmodifiableMap(parsed), nextId);
    }

    private static UUID uuidOf(final String text) {
        try {
            return UUID.fromString(text);
        } catch (final IllegalArgumentException notAUuid) {
            return new UUID(0L, 0L);
        }
    }

    private static String text(final String value) {
        return value == null ? "" : value;
    }

    /**
     * Files a ticket, writing it to {@code tickets.yml} before it is served.
     *
     * @param creator the player asking for help
     * @param creatorName the creator's name
     * @param message what the player needs help with
     * @return the filed ticket, carrying the id staff answer it by
     * @throws IllegalStateException if {@code tickets.yml} refused the write, naming the refusal
     */
    public Ticket submit(final UUID creator, final String creatorName, final String message) {
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Ticket ticket = new Ticket(current.getNextId(), creator, text(creatorName), text(message),
                    Status.OPEN, "", System.currentTimeMillis(), 0L, Collections.<Reply>emptyList());
            write(ticket, current.getNextId() + 1);
            this.snapshot = current.with(ticket, current.getNextId() + 1);
            return ticket;
        }
    }

    /**
     * Claims a ticket for a staff member, writing it to {@code tickets.yml} before the queue serves it.
     *
     * @param id the ticket id
     * @param staff the staff member taking it
     * @return the ticket as it now stands, or null when no ticket has that id
     * @throws IllegalStateException if {@code tickets.yml} refused the write
     */
    public Ticket claim(final int id, final String staff) {
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Ticket existing = current.get(id);
            if (existing == null) {
                return null;
            }
            final Ticket updated = existing.withStatus(Status.CLAIMED, text(staff), existing.getClosedAt());
            write(updated, current.getNextId());
            this.snapshot = current.with(updated, current.getNextId());
            return updated;
        }
    }

    /**
     * Adds a reply to a ticket, writing it to {@code tickets.yml} before the queue serves it.
     *
     * @param id the ticket id
     * @param author the replying player's UUID
     * @param authorName the replying player's name
     * @param message the reply
     * @return the ticket as it now stands, or null when no ticket has that id
     * @throws IllegalStateException if {@code tickets.yml} refused the write
     */
    public Ticket reply(final int id, final UUID author, final String authorName, final String message) {
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Ticket existing = current.get(id);
            if (existing == null) {
                return null;
            }
            final List<Reply> replies = new ArrayList<>(existing.getReplies());
            replies.add(new Reply(author, text(authorName), text(message), System.currentTimeMillis()));
            final Ticket updated = existing.withReplies(Collections.unmodifiableList(replies));
            write(updated, current.getNextId());
            this.snapshot = current.with(updated, current.getNextId());
            return updated;
        }
    }

    /**
     * Closes a ticket, writing it to {@code tickets.yml} before the queue serves it.
     *
     * @param id the ticket id
     * @param staff the staff member closing it
     * @return the ticket as it now stands, or null when no ticket has that id
     * @throws IllegalStateException if {@code tickets.yml} refused the write
     */
    public Ticket close(final int id, final String staff) {
        synchronized (this.writeLock) {
            final Snapshot current = this.snapshot;
            final Ticket existing = current.get(id);
            if (existing == null) {
                return null;
            }
            final Ticket updated = existing.withStatus(Status.CLOSED, text(staff), System.currentTimeMillis());
            write(updated, current.getNextId());
            this.snapshot = current.with(updated, current.getNextId());
            return updated;
        }
    }

    /**
     * How long the player must wait before filing another ticket.
     *
     * @param creator the player's UUID
     * @return the milliseconds left of the cooldown, zero when a ticket may be filed now
     */
    public long cooldownRemaining(final UUID creator) {
        final long cooldown = Math.max(0, cooldownSeconds()) * TimeUnit.SECONDS.toMillis(1L);
        if (cooldown == 0L || creator == null) {
            return 0L;
        }
        final Ticket latest = this.snapshot.latestBy(creator);
        if (latest == null) {
            return 0L;
        }
        final long elapsed = System.currentTimeMillis() - latest.getCreated();
        return elapsed >= cooldown ? 0L : cooldown - elapsed;
    }

    /**
     * The ticket with the given id.
     *
     * @param id the ticket id
     * @return the ticket, or null when no ticket has that id
     */
    public Ticket get(final int id) {
        return this.snapshot.get(id);
    }

    /**
     * Every ticket in the order they were filed.
     *
     * @return the tickets, never null
     */
    public List<Ticket> all() {
        return this.snapshot.all();
    }

    /**
     * The tickets in a given status, in the order they were filed.
     *
     * @param status the status to match
     * @return the tickets, never null
     */
    public List<Ticket> byStatus(final Status status) {
        final List<Ticket> matching = new ArrayList<>();
        for (final Ticket ticket : this.snapshot.all()) {
            if (ticket.getStatus() == status) {
                matching.add(ticket);
            }
        }
        return matching;
    }

    /**
     * The tickets a staff member may see: one per status they hold the node for.
     *
     * @param allowed the statuses the staff member holds a visibility node for
     * @return the visible tickets, never null
     */
    public List<Ticket> visible(final Collection<Status> allowed) {
        final List<Ticket> matching = new ArrayList<>();
        for (final Ticket ticket : this.snapshot.all()) {
            if (allowed.contains(ticket.getStatus())) {
                matching.add(ticket);
            }
        }
        return matching;
    }

    /**
     * How many tickets are still waiting for staff, from {@link Status#OPEN} and {@link Status#CLAIMED}.
     *
     * @return the count of waiting tickets
     */
    public int openCount() {
        int count = 0;
        for (final Ticket ticket : this.snapshot.all()) {
            if (ticket.getStatus().isWaiting()) {
                count++;
            }
        }
        return count;
    }

    private void write(final Ticket ticket, final int nextId) {
        final CommentedConfigurationNode stored = this.config.getRootNode().copy();
        final String path = "tickets." + ticket.getId();
        this.config.setProperty("next-id", nextId);
        this.config.setProperty(path + ".creator", ticket.getCreator().toString());
        this.config.setProperty(path + ".creator-name", ticket.getCreatorName());
        this.config.setProperty(path + ".message", ticket.getMessage());
        this.config.setProperty(path + ".status", ticket.getStatus().id());
        this.config.setProperty(path + ".handler", ticket.getHandler());
        this.config.setProperty(path + ".created", ticket.getCreated());
        this.config.setProperty(path + ".closed-at", ticket.getClosedAt());
        for (int index = 0; index < ticket.getReplies().size(); index++) {
            final Reply reply = ticket.getReplies().get(index);
            final String replyPath = path + ".replies." + index;
            this.config.setProperty(replyPath + ".author", reply.getAuthor().toString());
            this.config.setProperty(replyPath + ".author-name", reply.getAuthorName());
            this.config.setProperty(replyPath + ".message", reply.getMessage());
            this.config.setProperty(replyPath + ".at", reply.getAt());
        }
        try {
            this.config.writeNow();
        } catch (final ConfigurateException refused) {
            this.config.getRootNode().from(stored);
            throw new IllegalStateException("tickets.yml refused the write of ticket " + ticket.getId() + ": "
                    + refused.getMessage(), refused);
        }
    }

    /**
     * The seconds a player must wait between two tickets, from {@code tickets.cooldown-seconds}.
     *
     * @return the cooldown in seconds
     */
    public int cooldownSeconds() {
        return config().getInt("tickets.cooldown-seconds", DEFAULT_COOLDOWN_SECONDS);
    }

    /**
     * The longest message a ticket accepts, from {@code tickets.max-message-length}.
     *
     * @return the message length cap
     */
    public int maxMessageLength() {
        return config().getInt("tickets.max-message-length", DEFAULT_MAX_MESSAGE_LENGTH);
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }

    /** Every ticket the store serves, plus the id the next ticket will take. */
    private static final class Snapshot {

        private final Map<Integer, Ticket> tickets;
        private final int nextId;

        private Snapshot(final Map<Integer, Ticket> tickets, final int nextId) {
            this.tickets = tickets;
            this.nextId = nextId;
        }

        private static Snapshot empty() {
            return new Snapshot(Collections.<Integer, Ticket>emptyMap(), 1);
        }

        private int getNextId() {
            return this.nextId;
        }

        private Ticket get(final int id) {
            return this.tickets.get(Integer.valueOf(id));
        }

        private List<Ticket> all() {
            return Collections.unmodifiableList(new ArrayList<>(this.tickets.values()));
        }

        private Ticket latestBy(final UUID creator) {
            Ticket latest = null;
            for (final Ticket ticket : this.tickets.values()) {
                if (creator.equals(ticket.getCreator())
                        && (latest == null || ticket.getCreated() > latest.getCreated())) {
                    latest = ticket;
                }
            }
            return latest;
        }

        private Snapshot with(final Ticket ticket, final int nextId) {
            final Map<Integer, Ticket> copy = new LinkedHashMap<>(this.tickets);
            copy.put(Integer.valueOf(ticket.getId()), ticket);
            return new Snapshot(Collections.unmodifiableMap(copy), nextId);
        }
    }

    /** A parsed {@code tickets.yml} that is not yet the queue being served. */
    public static final class Candidate {

        private final CommentedConfigurationNode root;
        private final Snapshot snapshot;

        private Candidate(final CommentedConfigurationNode root, final Snapshot snapshot) {
            this.root = root;
            this.snapshot = snapshot;
        }
    }

    /** Where a ticket stands in the staff queue. */
    public enum Status {

        OPEN("open"),
        CLAIMED("claimed"),
        CLOSED("closed");

        private final String id;

        Status(final String id) {
            this.id = id;
        }

        /**
         * The word {@code tickets.yml} and {@code /ticket list} spell this status with.
         *
         * @return the status id
         */
        public String id() {
            return this.id;
        }

        /**
         * Reads a status back from its id, falling back to {@link #OPEN}.
         *
         * @param text the stored id
         * @return the status
         */
        public static Status of(final String text) {
            final String wanted = text == null ? "" : text.toLowerCase(Locale.ENGLISH);
            for (final Status status : values()) {
                if (status.id.equals(wanted)) {
                    return status;
                }
            }
            return OPEN;
        }

        /**
         * Whether a ticket in this status is still waiting for staff.
         *
         * @return true for {@link #OPEN} and {@link #CLAIMED}
         */
        public boolean isWaiting() {
            return this == OPEN || this == CLAIMED;
        }
    }

    /** One reply on a ticket. */
    public static final class Reply {

        private final UUID author;
        private final String authorName;
        private final String message;
        private final long at;

        private Reply(final UUID author, final String authorName, final String message, final long at) {
            this.author = author;
            this.authorName = authorName;
            this.message = message;
            this.at = at;
        }

        /** @return the replying player's UUID */
        public UUID getAuthor() {
            return this.author;
        }

        /** @return the replying player's name */
        public String getAuthorName() {
            return this.authorName;
        }

        /** @return what the reply said */
        public String getMessage() {
            return this.message;
        }

        /** @return when the reply was written, in epoch milliseconds */
        public long getAt() {
            return this.at;
        }
    }

    /** One player's request for help, and what staff did about it. */
    public static final class Ticket {

        private final int id;
        private final UUID creator;
        private final String creatorName;
        private final String message;
        private final Status status;
        private final String handler;
        private final long created;
        private final long closedAt;
        private final List<Reply> replies;

        private Ticket(final int id, final UUID creator, final String creatorName, final String message,
                       final Status status, final String handler, final long created, final long closedAt,
                       final List<Reply> replies) {
            this.id = id;
            this.creator = creator;
            this.creatorName = creatorName;
            this.message = message;
            this.status = status;
            this.handler = handler;
            this.created = created;
            this.closedAt = closedAt;
            this.replies = replies;
        }

        /** @return the id staff answer this ticket by */
        public int getId() {
            return this.id;
        }

        /** @return the creator's UUID */
        public UUID getCreator() {
            return this.creator;
        }

        /** @return the creator's name */
        public String getCreatorName() {
            return this.creatorName;
        }

        /** @return what the player needs help with */
        public String getMessage() {
            return this.message;
        }

        /** @return where the ticket stands in the queue */
        public Status getStatus() {
            return this.status;
        }

        /** @return the staff member who last moved the ticket, or an empty string */
        public String getHandler() {
            return this.handler;
        }

        /** @return when the ticket was filed, in epoch milliseconds */
        public long getCreated() {
            return this.created;
        }

        /** @return when the ticket was closed, in epoch milliseconds, or zero */
        public long getClosedAt() {
            return this.closedAt;
        }

        /** @return the replies in the order they were written */
        public List<Reply> getReplies() {
            return this.replies;
        }

        private Ticket withStatus(final Status newStatus, final String newHandler, final long newClosedAt) {
            return new Ticket(this.id, this.creator, this.creatorName, this.message, newStatus, newHandler,
                    this.created, newClosedAt, this.replies);
        }

        private Ticket withReplies(final List<Reply> newReplies) {
            return new Ticket(this.id, this.creator, this.creatorName, this.message, this.status, this.handler,
                    this.created, this.closedAt, newReplies);
        }
    }
}
