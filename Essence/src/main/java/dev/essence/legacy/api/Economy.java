package dev.essence.legacy.api;

/**
 * Do not use this class.
 * This class proxies {@link dev.essence.core.api.Economy}.
 * <p>
 * If you want to interact with Essence's economy, we recommend using Vault or {@link dev.essence.core.api.Economy}.
 *
 * @deprecated This subclass exists only so a plugin compiled against the EssentialsX-era package keeps
 *             linking. It adds nothing to {@link dev.essence.core.api.Economy}, and the methods it
 *             inherits throw {@link dev.essence.core.api.NoLoanPermittedException} rather than this
 *             package's subclass, so a catch block written against the old types misses. Use Vault for
 *             an economy other plugins share, or {@link dev.essence.core.api.Economy} directly.
 */
@Deprecated
public class Economy extends dev.essence.core.api.Economy {

}
