package dev.essence.core.api;

import dev.essence.core.IConf;
import dev.essence.legacy.api.IUser;
import org.bukkit.Location;

import java.util.Collection;
import java.util.concurrent.CompletableFuture;

/**
 * Provides access to the storage of jail locations. Maintainers should add methods to <i>this interface</i>.
 *
 * @deprecated External plugins should use {@link dev.essence.legacy.api.IJails} instead of this interface in case future APIs are added.
 */
@Deprecated
public interface IJails extends IConf {
    /**
     * Gets the location of the jail with the given name
     *
     * @param jailName The name of the jail
     * @return the location of the jail
     * @throws Exception if the jail does not exist
     */
    Location getJail(String jailName) throws Exception;

    /**
     * Gets a list of jails by names
     *
     * @return a list of jails, if there are none the list will be empty
     * @throws Exception
     */
    Collection<String> getList() throws Exception;

    /**
     * Gets the number of jails
     *
     * @return the size of the list of jails
     */
    int getCount();

    /**
     * Gets the name of the world a jail cell is recorded in, whether or not that world is loaded.
     *
     * <p>{@link #getJail(String)} cannot answer this: it resolves the recorded location, so a cell in a world that is
     * not loaded reads as a jail that does not exist. A caller that has to tell which worlds are still referenced
     * needs the name without resolving it.</p>
     *
     * <p>The default answers {@code null}, which a store that cannot say uses so a caller treats the cell as recorded
     * elsewhere rather than in a world it guessed.</p>
     *
     * @param jailName the jail name
     * @return the recorded world name, or null when the jail does not exist
     */
    default String getJailWorld(String jailName) {
        return null;
    }

    /**
     * Remove the jail with the given name, ignoring a name that matches no jail.
     *
     * @param jail the jail to remove
     * @throws Exception if the jail could not be removed
     * @deprecated a {@code void} method cannot tell a removed jail from a name that matched nothing. The
     *             implementation in {@link dev.essence.core.Jails} offers
     *             {@link dev.essence.core.Jails#removeJailIfPresent(String) removeJailIfPresent}, which
     *             returns that; this method is kept because a plugin compiled against 1.0.4 calls it, and
     *             a return-type change is a {@code NoSuchMethodError} rather than a compile error.
     */
    @Deprecated
    void removeJail(String jail) throws Exception;

    /**
     * Attempts to send the given user to the given jail
     *
     * @param user   the user to send to jail
     * @param jail   the jail to send the user to
     * @param future Future which is completed with the success status of the execution
     * @throws Exception if the user is offline or jail does not exist
     */
    void sendToJail(IUser user, String jail, CompletableFuture<Boolean> future) throws Exception;

    /**
     * Set a new jail with the given name and location
     *
     * @param jailName the name of the jail being set
     * @param loc      the location of the jail being set
     * @throws Exception
     */
    void setJail(String jailName, Location loc) throws Exception;

    /**
     * Begins a transaction
     */
    void startTransaction();

    /**
     * Ends the current transaction and saves the state
     */
    void stopTransaction(boolean blocking);
}
