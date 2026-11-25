package dev.essence.legacy.api;

/**
 * @deprecated You should use {@link dev.essence.core.api.NoLoanPermittedException} instead of this class.
 */
@Deprecated
public class NoLoanPermittedException extends TranslatableException {
    public NoLoanPermittedException() {
        super("negativeBalanceError");
    }
}
