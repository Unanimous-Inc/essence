package dev.essence.core.signs;

import dev.essence.legacy.api.TranslatableException;

public class SignException extends TranslatableException {
    public SignException(final String tlKey, final Object... args) {
        super(tlKey, args);
    }

    public SignException(final Throwable cause, final String tlKey, final Object... args) {
        super(tlKey, args);
        setCause(cause);
    }
}
