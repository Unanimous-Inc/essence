package dev.essence.legacy.api.events;

import dev.essence.legacy.api.IUser;
import org.bukkit.event.HandlerList;

/**
 * Fired when a player's flight status is toggled using /fly.
 */
public class FlyStatusChangeEvent extends StatusChangeEvent {
    private static final HandlerList handlers = new HandlerList();

    public FlyStatusChangeEvent(final IUser affected, final IUser controller, final boolean value) {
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
