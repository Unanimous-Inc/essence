package dev.essence.core.commands;

import dev.essence.legacy.api.TranslatableException;

public class InvalidModifierException extends TranslatableException {
    public InvalidModifierException() {
        super("invalidModifier");
    }
}
