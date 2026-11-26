package dev.essence.legacy.api;

import dev.essence.core.adventure.AdventureUtil;

import static dev.essence.core.I18n.tlLiteral;

/**
 * This exception should be thrown during commands with messages that should be translated.
 */
public class TranslatableException extends Exception {
    private final String tlKey;
    private final Object[] args;

    public TranslatableException(String tlKey, Object... args) {
        this(null, tlKey, args);
    }

    public TranslatableException(Throwable cause, String tlKey, Object... args) {
        this.tlKey = tlKey;
        this.args = args;
        if (cause != null) {
            initCause(cause);
        }
    }

    /**
     * Sets a cause.
     */
    public TranslatableException setCause(Throwable cause) {
        initCause(cause);
        return this;
    }

    public String getTlKey() {
        return tlKey;
    }

    public Object[] getArgs() {
        return args;
    }

    @Override
    public String getMessage() {
        final String literal = tlLiteral(tlKey, args);
        return AdventureUtil.getAdventureFacet().miniToLegacy(literal);
    }
}
