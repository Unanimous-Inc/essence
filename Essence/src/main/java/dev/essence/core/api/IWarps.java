package dev.essence.core.api;

import dev.essence.core.IConf;
import dev.essence.core.IUser;
import dev.essence.core.commands.WarpNotFoundException;
import org.bukkit.Location;

import java.io.File;
import java.util.Collection;
import java.util.UUID;

/**
 * Provides access to the storage of warp locations. Maintainers should add methods to <i>this interface</i>.
 *
 * @deprecated External plugins should use {@link dev.essence.legacy.api.IWarps} instead of this interface, in case future APIs are added.
 */
@Deprecated
public interface IWarps extends IConf {
    /**
     * Get a warp by name
     *
     * @param warp - Warp name
     * @return - Location the warp is set to
     * @throws WarpNotFoundException When the warp is not found
     */
    Location getWarp(String warp) throws WarpNotFoundException;

    /**
     * Checks if the provided name is a warp.
     *
     * @param name The warp name.
     * @return true if a warp by that name exists.
     */
    boolean isWarp(String name);

    /**
     * Gets a list of warps
     *
     * @return - A {@link Collection} of warps
     */
    Collection<String> getList();

    /**
     * Gets the number of warps
     *
     * @return the size of the list of warps
     */
    int getCount();

    /**
     * Delete a warp from the warp DB
     *
     * @param name - Name of warp
     * @throws Exception If the warp could not be removed
     */
    void removeWarp(String name) throws Exception;

    /**
     * Set a warp.
     *
     * <p>A name that matches an existing warp in another case updates that warp rather than adding a second one, and
     * the store then holds the name as given: a warp has one entry, and the listing shows the spelling set last.</p>
     *
     * @param name - Name of warp
     * @param loc  - Location of warp
     * @throws Exception If the warp could not be set
     */
    void setWarp(String name, Location loc) throws Exception;

    /**
     * Set a warp.
     *
     * <p>See {@link #setWarp(String, Location)} for how a name that matches an existing warp in another case is
     * treated.</p>
     *
     * @param user - User of warp
     * @param name - Name of warp
     * @param loc  - Location of warp
     * @throws Exception If the warp could not be set
     */
    void setWarp(IUser user, String name, Location loc) throws Exception;

    /**
     * Gets Lastowner UUID
     *
     * @param warp - Name of warp
     * @throws WarpNotFoundException If the warp is not found
     */
    UUID getLastOwner(String warp) throws WarpNotFoundException;

    /**
     * Check to see if the file is empty
     *
     * @return Whether or not the file is empty
     */
    boolean isEmpty();

    /**
     * The spelling a warp is stored under, resolved whatever case the caller typed, because the per-warp
     * permission node and the warp's trade name are configured against the spelling the listing shows.
     *
     * <p>A name no warp answers to is returned as given: existence is {@link #isWarp(String)}'s answer, and a store
     * that cannot say keeps the name it was handed rather than silently resolving it to something else.</p>
     *
     * @param warp - Name of warp
     * @return the stored spelling, or {@code warp} when this store has no warp by that name
     */
    default String canonicalName(String warp) {
        return warp;
    }

    /**
     * Gets the name of the world a warp is recorded in, whether or not that world is currently loaded.
     *
     * <p>{@link #getWarp(String)} cannot answer this: it resolves the recorded location, so a warp whose world is
     * not loaded reads as a warp that does not exist. A caller that has to tell "<i>that warp is not set</i>" from
     * "<i>that warp is set up for a world that is not loaded</i>" needs the name without resolving it.</p>
     *
     * <p>The default answers {@code null}, which a store that cannot say uses so a caller falls back to a message
     * that names no world rather than one that names a wrong one.</p>
     *
     * @param warp - Name of warp
     * @return the recorded world name, or {@code null} when the warp does not exist
     */
    default String getWarpWorld(String warp) {
        return null;
    }

    /**
     * @deprecated This method relates to the abandoned 3.x storage refactor and is not implemented.
     */
    @Deprecated
    File getWarpFile(String name) throws dev.essence.legacy.api.InvalidNameException;
}
