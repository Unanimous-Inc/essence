package dev.essence.legacy.api.events;

import dev.essence.legacy.api.IUser;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

/**
 * Fired when a player's nickname is changed.
 *
 * <p>Essence corrects the upstream #3043 parameter swap:
 * {@link #getAffected()} returns the player whose nickname changed and
 * {@link #getController()} returns the command sender.</p>
 */
public class NickChangeEvent extends StateChangeEvent implements Cancellable {
    private static final HandlerList handlers = new HandlerList();
    private final String newValue;

    public NickChangeEvent(final IUser affected, final IUser controller, final String value) {
        super(affected, controller);
        this.newValue = value;
    }

    public String getValue() {
        return newValue;
    }

    /**
     * Get the user whose nickname changed.
     *
     * @return The affected user.
     */
    @Override
    public IUser getAffected() {
        return super.getAffected();
    }

    /**
     * Get the user who caused the nickname change.
     *
     * @return The controller user, or null when changed by the console.
     */
    @Override
    public IUser getController() {
        return super.getController();
    }

    @Override
    public HandlerList getHandlers() {
        return handlers;
    }

    public static HandlerList getHandlerList() {
        return handlers;
    }
}
