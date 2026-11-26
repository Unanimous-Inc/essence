package dev.essence.core.api;

import dev.essence.legacy.api.TranslatableException;

/**
 * @deprecated This exception is unused. Use {@link dev.essence.legacy.api.InvalidWorldException} instead.
 */
@Deprecated
public class InvalidWorldException extends TranslatableException {
    private final String world;

    public InvalidWorldException(final String world) {
        super("invalidWorld");
        this.world = world;
    }

    public String getWorld() {
        return this.world;
    }
}
