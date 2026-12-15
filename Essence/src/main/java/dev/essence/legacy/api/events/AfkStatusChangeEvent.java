package dev.essence.legacy.api.events;

import dev.essence.legacy.api.IUser;
import org.bukkit.event.HandlerList;

/**
 * Fired when a player's AFK status changes.
 */
public class AfkStatusChangeEvent extends StatusChangeEvent {
    private static final HandlerList handlers = new HandlerList();
    private final Cause cause;

    /**
     * @param affected the user whose AFK status changed
     * @param value    the new AFK state
     * @deprecated the three-argument form names why the status changed, which is what a listener usually
     *             needs; this one reports {@link Cause#UNKNOWN} and cannot be told apart from a real
     *             unknown. Use {@link #AfkStatusChangeEvent(IUser, boolean, Cause)}.
     */
    @Deprecated
    public AfkStatusChangeEvent(final IUser affected, final boolean value) {
        this(affected, value, Cause.UNKNOWN);
    }

    public AfkStatusChangeEvent(final IUser affected, final boolean value, final Cause cause) {
        super(affected, affected, value);
        this.cause = cause;
    }

    public Cause getCause() {
        return cause;
    }

    @Override
    public HandlerList getHandlers() {
        return handlers;
    }

    public static HandlerList getHandlerList() {
        return handlers;
    }

    /**
     * The cause of the AFK status change.
     */
    public enum Cause {
        ACTIVITY,
        MOVE,
        INTERACT,
        COMMAND,
        JOIN,
        CHAT,
        QUIT,
        UNKNOWN
    }
}
