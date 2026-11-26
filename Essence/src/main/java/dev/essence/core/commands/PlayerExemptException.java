package dev.essence.core.commands;

import dev.essence.legacy.api.TranslatableException;

public class PlayerExemptException extends TranslatableException {
    public PlayerExemptException(String tlKey, Object... args) {
        super(tlKey, args);
    }
}
