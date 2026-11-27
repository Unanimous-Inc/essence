package dev.essence.legacy.api.events;

import dev.essence.legacy.api.IUser;
import org.bukkit.event.HandlerList;

/**
 * Fired when a player's vanish status changes due to the /vanish command.
 * <p>
 * For other cases where the player's vanish status changes, you should listen on PlayerJoinEvent and
 * check with {@link IUser#isVanished()}.
 *
 * <p>Essence corrects the upstream #2604 parameter swap: {@link #getAffected()}
 * returns the player whose vanish status changed, and {@link #getController()}
 * returns the command sender (null for console).</p>
 */
public class VanishStatusChangeEvent extends StatusChangeEvent {
    private static final HandlerList handlers = new HandlerList();

    public VanishStatusChangeEvent(final IUser affected, final IUser controller, final boolean value) {
        super(affected, controller, value);
    }

    @Override
    public HandlerList getHandlers() {
        return handlers;
    }

    public static HandlerList getHandlerList() {
        return handlers;
    }
}
