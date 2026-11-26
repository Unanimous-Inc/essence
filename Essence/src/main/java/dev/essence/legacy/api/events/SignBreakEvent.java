package dev.essence.legacy.api.events;

import dev.essence.core.signs.EssenceSign;
import dev.essence.legacy.api.IUser;
import org.bukkit.event.HandlerList;

/**
 * Fired when an Essence sign is broken.
 *
 * This is primarily intended for use with Essence's sign abstraction - external plugins should not listen on this event.
 */
public class SignBreakEvent extends SignEvent {
    private static final HandlerList handlers = new HandlerList();

    public SignBreakEvent(final EssenceSign.ISign sign, final EssenceSign essSign, final IUser user) {
        super(sign, essSign, user);
    }

    @Override
    public HandlerList getHandlers() {
        return handlers;
    }

    public static HandlerList getHandlerList() {
        return handlers;
    }
}
