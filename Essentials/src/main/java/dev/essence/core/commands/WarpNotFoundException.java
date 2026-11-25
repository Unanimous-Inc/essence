package dev.essence.core.commands;

import dev.essence.legacy.api.TranslatableException;

public class WarpNotFoundException extends TranslatableException {
    public WarpNotFoundException() {
        super("warpNotExist");
    }
}
