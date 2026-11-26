package dev.essence.legacy.api;

/**
 * @deprecated This is unused - see {@link dev.essence.core.api.UserDoesNotExistException}.
 */
@Deprecated
public class UserDoesNotExistException extends TranslatableException {
    public UserDoesNotExistException(final String name) {
        super("userDoesNotExist", name);
    }
}
