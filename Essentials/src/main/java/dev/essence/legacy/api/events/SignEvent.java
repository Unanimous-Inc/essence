package dev.essence.legacy.api.events;

import dev.essence.core.signs.EssentialsSign;
import dev.essence.core.signs.EssentialsSign.ISign;
import dev.essence.legacy.api.IUser;
import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;

/**
 * This handles common boilerplate for other SignEvent
 */
public abstract class SignEvent extends Event implements Cancellable {
    final ISign sign;
    final EssentialsSign essSign;
    final IUser user;
    private boolean cancelled = false;

    public SignEvent(final ISign sign, final EssentialsSign essSign, final IUser user) {
        super(!Bukkit.getServer().isPrimaryThread());
        this.sign = sign;
        this.essSign = essSign;
        this.user = user;
    }

    public ISign getSign() {
        return sign;
    }

    public EssentialsSign getEssentialsSign() {
        return essSign;
    }

    public IUser getUser() {
        return user;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(final boolean cancelled) {
        this.cancelled = cancelled;
    }
}
