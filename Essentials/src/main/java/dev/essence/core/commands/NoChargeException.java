package dev.essence.core.commands;

public class NoChargeException extends Exception {
    public NoChargeException() {
        super("Will charge later");
    }
}
