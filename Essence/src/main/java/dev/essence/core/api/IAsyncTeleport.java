package dev.essence.core.api;

import dev.essence.core.Trade;
import dev.essence.legacy.api.IUser;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;

import java.util.concurrent.CompletableFuture;

/**
 * Manages Essence's teleport functionality for a player.
 * Use this if you want to access Essence's async/safe teleport functionality and teleport warmups and cooldowns.
 *
 * <h2>What the future says</h2>
 *
 * <p>Every method here takes a future and completes it when the outcome is known, never when the
 * attempt starts. A teleport that takes a warmup, a cooldown, a safety check or an asynchronous chunk
 * load is still pending until the player has moved or the outcome is settled, so a caller may rely on
 * the value it reads:</p>
 * <ul>
 *     <li>{@code true} - the teleport happened;</li>
 *     <li>{@code false} - the teleport was refused, which is a normal answer rather than an error: a
 *     cooldown, a {@code PreTeleportEvent} or a {@code PlayerTeleportEvent} another plugin cancelled.
 *     Nothing is charged for a refusal, and a cooldown is announced to the teleportee, so a caller that
 *     reads {@code false} has nothing left to explain;</li>
 *     <li>completed exceptionally, with the cause - the teleport failed and the player is where they
 *     started, for example because the target world could not be loaded or the destination is unsafe
 *     with teleport safety disabled. A caller logs the cause.</li>
 * </ul>
 *
 * <p>{@link #now(Location, boolean, PlayerTeleportEvent.TeleportCause, CompletableFuture)} and
 * {@link #now(Player, boolean, PlayerTeleportEvent.TeleportCause, CompletableFuture)} answer the same
 * way for the same refusal: neither leaves the future unanswered where the other completes it, and
 * neither reports an outcome the other would not.</p>
 */
public interface IAsyncTeleport {

    /**
     * Used to skip teleportPlayer delay when teleporting someone to a location or player.
     *
     * @param loc      - Where should the player end up
     * @param cooldown - If cooldown should be enforced
     * @param cause    - The reported teleportPlayer cause
     * @param future   - Future which is completed with the outcome of the teleport, as described above
     */
    void now(Location loc, boolean cooldown, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Used to skip teleportPlayer delay when teleporting someone to a location or player.
     *
     * @param entity   - Where should the player end up
     * @param cooldown - If cooldown should be enforced
     * @param cause    - The reported teleportPlayer cause
     * @param future   - Future which is completed with the outcome of the teleport, as described above
     */
    void now(Player entity, boolean cooldown, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Used to skip all safety checks while teleporting a player asynchronously.
     *
     * @param loc    - Where should the player end up
     * @param cause  - The reported teleportPlayer cause
     * @param future - Future which is completed with the outcome of the teleport, as described above
     */
    void nowUnsafe(Location loc, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Teleport a player to a specific location
     *
     * @param loc       - Where should the player end up
     * @param chargeFor - What the user will be charged if teleportPlayer is successful
     * @param cause     - The reported teleportPlayer cause.
     * @param future    - Future which is completed with the outcome of the teleport, as described above
     */
    void teleport(Location loc, Trade chargeFor, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Teleport a player to a specific player
     *
     * @param entity    - Where should the player end up
     * @param chargeFor - What the user will be charged if teleportPlayer is successful
     * @param cause     - The reported teleportPlayer cause
     * @param future    - Future which is completed with the outcome of the teleport, as described above
     */
    void teleport(Player entity, Trade chargeFor, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Teleport a player to a specific location
     *
     * @param otherUser - Which user will be teleported
     * @param loc       - Where should the player end up
     * @param chargeFor - What the user will be charged if teleportPlayer is successful
     * @param cause     - The reported teleportPlayer cause
     * @param future    - Future which is completed with the outcome of the teleport, as described above
     */
    void teleportPlayer(IUser otherUser, Location loc, Trade chargeFor, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Teleport a player to a specific player
     *
     * @param otherUser - Which user will be teleported
     * @param entity    - Where should the player end up
     * @param chargeFor - What the user will be charged if teleportPlayer is successful
     * @param cause     - The reported teleportPlayer cause
     * @param future    - Future which is completed with the outcome of the teleport, as described above
     */
    void teleportPlayer(IUser otherUser, Player entity, Trade chargeFor, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Teleport wrapper used to handle tp fallback on /jail and /home
     *
     * @param chargeFor - What the user will be charged if teleportPlayer is successful
     * @param cause     - The reported teleportPlayer cause
     * @param future    - Future which is completed with the outcome of the teleport, as described above
     */
    void respawn(final Trade chargeFor, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Teleport wrapper used to handle /warp teleports
     *
     * @param otherUser - Which user will be teleported
     * @param warp      - The name of the warp the user will be teleported too.
     * @param chargeFor - What the user will be charged if teleportPlayer is successful
     * @param cause     - The reported teleportPlayer cause
     * @param future    - Future which is completed with the outcome of the teleport, as described above
     */
    void warp(IUser otherUser, String warp, Trade chargeFor, PlayerTeleportEvent.TeleportCause cause, CompletableFuture<Boolean> future);

    /**
     * Teleport wrapper used to handle /back teleports
     *
     * @param chargeFor - What the user will be charged if teleportPlayer is successful
     * @param future    - Future which is completed with the outcome of the teleport, as described above
     */
    void back(Trade chargeFor, CompletableFuture<Boolean> future);

    /**
     * Teleport wrapper used to handle /back teleports that
     * are executed by a different player with this
     * instance of teleport as a target.
     *
     * @param teleporter - The user performing the /back command.
     *                   This value may be {@code null} to indicate console.
     * @param chargeFor  - What the {@code teleporter} will be charged if teleportPlayer is successful
     * @param future     - Future which is completed with the outcome of the teleport, as described above
     */
    void back(IUser teleporter, Trade chargeFor, CompletableFuture<Boolean> future);

    /**
     * Teleport wrapper used to handle throwing user home after a jail sentence
     *
     * @param future - Future which is completed with the outcome of the teleport, as described above
     */
    void back(CompletableFuture<Boolean> future);

}
