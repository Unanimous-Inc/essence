package dev.essence.core;

import dev.essence.legacy.api.TranslatableException;

public class ChargeException extends TranslatableException {
    public ChargeException(String tlKey, Object... args) {
        super(tlKey, args);
    }
}
