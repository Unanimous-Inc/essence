package dev.essence.core.commands;

import dev.essence.legacy.api.TranslatableException;

public class PlayerNotFoundException extends TranslatableException {
    public PlayerNotFoundException() {
        super("playerNotFound");
    }
}
