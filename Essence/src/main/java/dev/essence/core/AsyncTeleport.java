package dev.essence.core;

import dev.essence.core.api.IAsyncTeleport;
import dev.essence.core.commands.WarpNotFoundException;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.DurationFormat;
import dev.essence.core.utils.LocationUtil;
import io.papermc.lib.PaperLib;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.IUser;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.UserWarpEvent;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import dev.essence.legacy.api.events.teleport.TeleportWarmupEvent;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;

import java.math.BigDecimal;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.logging.Level;

/**
 * Runs one player's teleports: the cooldown, the safety checks, and the move itself.
 *
 * <h2>The future a teleport answers with</h2>
 *
 * <p>A future handed to any teleport here completes when the outcome is known, never when the attempt
 * starts, and answers in one of three ways:</p>
 * <ul>
 *     <li>{@code true} once the teleport happened;</li>
 *     <li>{@code false} when it was refused, which is a normal answer rather than an error: a cooldown,
 *     a {@code PreTeleportEvent} another plugin cancelled, or a {@code PlayerTeleportEvent} it cancelled
 *     before the player moved. Nothing is charged for a refusal and a cooldown is announced to the
 *     teleportee, so a caller that reads {@code false} has nothing left to explain;</li>
 *     <li>completed exceptionally, with the cause, when the teleport failed and left the player where
 *     they started: a target world that could not be loaded, a destination that is unsafe with teleport
 *     safety disabled, a passenger that could not be dismounted, or a target player who can no longer be
 *     resolved. A caller logs the cause.</li>
 * </ul>
 *
 * <p>{@link #now(Location, boolean, TeleportCause, CompletableFuture)} and
 * {@link #now(Player, boolean, TeleportCause, CompletableFuture)} answer the same way for the same
 * refusal: neither completes the future where the other throws, and neither reports an outcome the
 * other would not.</p>
 */
public class AsyncTeleport implements IAsyncTeleport {
    private final IUser teleportOwner;
    private final IEssence ess;
    private AsyncTimedTeleport timedTeleport;

    private TeleportType tpType;

    /**
     * How long a task handed to the server's main thread is given before the caller stops waiting for it. The task
     * runs on the next tick, so this is a hundred ticks of a healthy queue: reaching it means the main thread is not
     * running its own queue at all. Five seconds rather than an hour, because a teleport that waits an hour is an
     * unbounded wait wearing a deadline.
     */
    private static final long MAIN_THREAD_TASK_TIMEOUT_SECONDS = 5;

    public AsyncTeleport(final IUser user, final IEssence ess) {
        this.teleportOwner = user;
        this.ess = ess;
        tpType = TeleportType.NORMAL;
    }

    public void cooldown(final boolean check) throws Throwable {
        final CompletableFuture<Boolean> exceptionFuture = new CompletableFuture<>();
        if (cooldown(check, exceptionFuture)) {
            try {
                exceptionFuture.get();
            } catch (final ExecutionException e) {
                throw e.getCause();
            }
        }
    }

    public boolean cooldown(final boolean check, final CompletableFuture<Boolean> future) {
        final Calendar time = new GregorianCalendar();
        if (teleportOwner.getLastTeleportTimestamp() > 0) {
            // Take the current time, and remove the delay from it.
            final double cooldown = ess.getSettings().getTeleportCooldown();
            final Calendar earliestTime = new GregorianCalendar();
            earliestTime.add(Calendar.SECOND, -(int) cooldown);
            earliestTime.add(Calendar.MILLISECOND, -(int) ((cooldown * 1000.0) % 1000.0));
            // This value contains the most recent time a teleportPlayer could have been used that would allow another use.
            final long earliestLong = earliestTime.getTimeInMillis();

            // When was the last teleportPlayer used?
            final long lastTime = teleportOwner.getLastTeleportTimestamp();

            if (lastTime > time.getTimeInMillis()) {
                // This is to make sure time didn't get messed up on last teleportPlayer use.
                // If this happens, let's give the user the benifit of the doubt.
                teleportOwner.setLastTeleportTimestamp(time.getTimeInMillis());
                return false;
            } else if (lastTime > earliestLong
                && cooldownApplies()) {
                time.setTimeInMillis(lastTime);
                time.add(Calendar.SECOND, (int) cooldown);
                time.add(Calendar.MILLISECOND, (int) ((cooldown * 1000.0) % 1000.0));
                future.completeExceptionally(new TranslatableException("timeBeforeTeleport",
                        DurationFormat.format(time.getTimeInMillis() - System.currentTimeMillis())));
                return true;
            }
        }
        // if justCheck is set, don't update lastTeleport; we're just checking
        if (!check) {
            teleportOwner.setLastTeleportTimestamp(time.getTimeInMillis());
        }
        return false;
    }

    private boolean cooldownApplies() {
        boolean applies = true;
        final String globalBypassPerm = "essence.teleport.cooldown.bypass";
        switch (tpType) {
            case NORMAL:
                applies = !teleportOwner.isAuthorized(globalBypassPerm);
                break;
            case BACK:
                applies = !(teleportOwner.isAuthorized(globalBypassPerm) &&
                    teleportOwner.isAuthorized("essence.teleport.cooldown.bypass.back"));
                break;
            case TPA:
                applies = !(teleportOwner.isAuthorized(globalBypassPerm) &&
                    teleportOwner.isAuthorized("essence.teleport.cooldown.bypass.tpa"));
                break;
        }
        return applies;
    }

    private void warnUser(final IUser user, final double delay) {
        final Calendar c = new GregorianCalendar();
        c.add(Calendar.SECOND, (int) delay);
        c.add(Calendar.MILLISECOND, (int) ((delay * 1000.0) % 1000.0));
        user.sendTl("dontMoveMessage", DateUtil.formatDateDiff(c.getTimeInMillis()));
    }

    @Override
    public void now(final Location loc, final boolean cooldown, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        if (cooldown && this.cooldownRefused(false, future)) {
            return;
        }
        final ITarget target = new LocationTarget(loc);
        this.nowAsync(this.teleportOwner, target, cause, future);
    }

    @Override
    public void now(final Player entity, final boolean cooldown, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        if (cooldown && this.cooldownRefused(false, future)) {
            return;
        }
        final ITarget target = new PlayerTarget(entity);
        final Location destination = entity.getLocation();
        this.nowAsync(this.teleportOwner, target, cause, future);
        future.thenAccept(success -> {
            if (success) {
                this.teleportOwner.sendTl("teleporting", destination.getWorld().getName(), destination.getBlockX(), destination.getBlockY(), destination.getBlockZ());
            }
        });
    }

    @Override
    public void nowUnsafe(Location loc, TeleportCause cause, CompletableFuture<Boolean> future) {
        final CompletableFuture<Boolean> paperFuture = PaperLib.teleportAsync(teleportOwner.getBase(), loc, cause);
        paperFuture.thenAccept(future::complete);
        paperFuture.exceptionally(future::completeExceptionally);
    }

    /**
     * Runs a task on the server's main thread from wherever the caller is, and never waits for it without a deadline.
     *
     * <p>The task runs on the next tick, so five seconds is a hundred ticks of a healthy queue: an expiry here means
     * the main thread is not running its own queue at all, which an operator should read as a fault rather than as a
     * slow moment. The wait this replaced had no deadline, so a caller on any other thread - a plugin teleporting a
     * player once its async lookup returned - stayed blocked for the life of the process and the teleport's future
     * never completed, which also stopped the cooldown refund and the charge that read it.</p>
     *
     * @param runnable the task to run on the main thread
     * @param what the task, named in the log line an expiry writes
     * @param target where the teleport was going, named in the same line
     * @throws ExecutionException when the task itself failed, with its cause
     * @throws InterruptedException when the caller was interrupted while waiting
     * @throws TimeoutException when the main thread had not run the task within its deadline
     */
    private void runOnMain(final Runnable runnable, final String what, final ITarget target) throws ExecutionException, InterruptedException, TimeoutException {
        if (Bukkit.isPrimaryThread()) {
            runnable.run();
            return;
        }
        final CompletableFuture<Object> taskLock = new CompletableFuture<>();
        Bukkit.getScheduler().runTask(ess, () -> {
            try {
                runnable.run();
            } catch (final Throwable thrown) {
                // A task that throws leaves the caller waiting on a lock nothing will ever complete otherwise.
                taskLock.completeExceptionally(thrown);
                return;
            }
            taskLock.complete(new Object());
        });
        try {
            taskLock.get(MAIN_THREAD_TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (final TimeoutException stuck) {
            ess.getLogger().log(Level.SEVERE, "The teleport for " + teleportOwner.getName() + " to " + describe(target)
                    + " is not happening: " + what + " never ran on the main thread within "
                    + MAIN_THREAD_TASK_TIMEOUT_SECONDS + " seconds, so the server's main thread is not running its own"
                    + " queue.");
            throw stuck;
        }
    }

    /**
     * Names a teleport target for a log line, without failing the line: a player target who left before the teleport
     * started cannot be resolved, and that is the state this reports rather than an exception raised while logging.
     *
     * @param target where the teleport was going
     * @return the destination in words
     */
    private String describe(final ITarget target) {
        try {
            final Location where = target.getLocation();
            return where.getWorld().getName() + " " + where.getBlockX() + ", " + where.getBlockY() + ", "
                    + where.getBlockZ();
        } catch (final RuntimeException unresolvable) {
            return "a target that can no longer be resolved";
        }
    }

    protected void nowAsync(final IUser teleportee, final ITarget target, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        cancel(false);

        final PreTeleportEvent event = new PreTeleportEvent(teleportee, cause, target);
        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            future.complete(false);
            return;
        }

        if (!ess.getSettings().isForcePassengerTeleport() && !teleportee.getBase().isEmpty()) {
            if (!ess.getSettings().isTeleportPassengerDismount()) {
                failTeleport(teleportee, future, new TranslatableException("passengerTeleportFail"));
                return;
            }

            try {
                runOnMain(() -> teleportee.getBase().eject(), "dismounting a passenger", target); //EntityDismountEvent requires a sync context.
            } catch (final TimeoutException timedOut) {
                // The dismount never ran, so the player is still carrying their passenger and has not moved. Answering
                // the future is what lets the cooldown this teleport stamped be given back and the sender be told.
                failTeleport(teleportee, future, new TranslatableException(timedOut, "teleportRefused"));
                return;
            } catch (final ExecutionException | InterruptedException e) {
                failTeleport(teleportee, future, e);
                return;
            }
        }

        final Location backPoint = teleportee.isAuthorized("essence.back.onteleport")
                ? teleportee.getBase().getLocation() : null;

        final Location targetLoc;
        try {
            targetLoc = target.getLocation();
        } catch (final NullPointerException ex) {
            // A player target who left before the teleport started cannot be resolved any more. The location
            // overload reports the same failure through the future, so this one answers that way instead of
            // throwing out of the method and leaving the future unanswered.
            failTeleport(teleportee, future, ex);
            return;
        }
        if (ess.getSettings().isTeleportSafetyEnabled() && !ess.getSettings().isForceDisableTeleportSafety() && LocationUtil.isBlockOutsideWorldBorder(targetLoc.getWorld(), targetLoc.getBlockX(), targetLoc.getBlockZ())) {
            targetLoc.setX(LocationUtil.getXInsideWorldBorder(targetLoc.getWorld(), targetLoc.getBlockX()));
            targetLoc.setZ(LocationUtil.getZInsideWorldBorder(targetLoc.getWorld(), targetLoc.getBlockZ()));
        }
        PaperLib.getChunkAtAsync(targetLoc.getWorld(), targetLoc.getBlockX() >> 4, targetLoc.getBlockZ() >> 4, true, true).thenAccept(chunk -> {
            this.move(teleportee, targetLoc, chunk, cause, future, backPoint);
        }).exceptionally(th -> {
            failTeleport(teleportee, future, th);
            return null;
        });
    }

    /**
     * Moves the teleportee to the destination whose chunk was loaded, and hands the future what the
     * teleport did rather than the fact that it was started.
     *
     * <p>A move the server refuses - a {@code PlayerTeleportEvent} another plugin cancelled - completes
     * the future {@code false}, because it is a refusal; a move whose own future fails completes it
     * exceptionally with that cause, so a caller can log it.</p>
     *
     * @param teleportee the user being moved
     * @param destination where the player ends up
     * @param chunk the loaded chunk under the destination
     * <p>The back point this teleport replaces is written only once it happened: a teleport that was
     * refused leaves the point {@code /back} would have returned the player to untouched.</p>
     *
     * @param cause the reported teleport cause
     * @param future the future the teleport was started with
     * @param backPoint where the player stood when the teleport started, or {@code null} when
     *                  {@code /back} does not record one for them
     */
    private void move(final IUser teleportee, final Location destination, final Chunk chunk, final TeleportCause cause, final CompletableFuture<Boolean> future, final Location backPoint) {
        final CompletableFuture<Boolean> teleport;
        if (LocationUtil.isBlockUnsafeForUser(ess, teleportee, chunk.getWorld(), destination.getBlockX(), destination.getBlockY(), destination.getBlockZ())) {
            if (!ess.getSettings().isTeleportSafetyEnabled()) {
                failTeleport(teleportee, future, new TranslatableException("unsafeTeleportDestination", destination.getWorld().getName(), destination.getBlockX(), destination.getBlockY(), destination.getBlockZ()));
                return;
            }
            if (ess.getSettings().isForceDisableTeleportSafety()) {
                //The chunk we're teleporting to is 100% going to be loaded here, no need to teleport async.
                teleport = CompletableFuture.completedFuture(teleportee.getBase().teleport(destination, cause));
            } else {
                final Location safe;
                try {
                    safe = LocationUtil.getSafeDestination(ess, teleportee, destination);
                } catch (final Exception ex) {
                    failTeleport(teleportee, future, ex);
                    return;
                }
                //There's a chance the safer location is outside the loaded chunk so still teleport async here.
                teleport = PaperLib.teleportAsync(teleportee.getBase(), safe, cause);
            }
        } else if (ess.getSettings().isForceDisableTeleportSafety()) {
            //The chunk we're teleporting to is 100% going to be loaded here, no need to teleport async.
            teleport = CompletableFuture.completedFuture(teleportee.getBase().teleport(destination, cause));
        } else {
            final Location target = ess.getSettings().isTeleportToCenterLocation() ? LocationUtil.getRoundedDestination(destination) : destination;
            //There's a *small* chance the rounded destination produces a location outside the loaded chunk so still teleport async here.
            teleport = PaperLib.teleportAsync(teleportee.getBase(), target, cause);
        }
        teleport.whenComplete((moved, failure) -> {
            if (failure != null) {
                failTeleport(teleportee, future, failure);
                return;
            }
            if (Boolean.TRUE.equals(moved) && backPoint != null && teleportee instanceof UserData) {
                ((UserData) teleportee).setLastLocation(backPoint);
            }
            future.complete(Boolean.TRUE.equals(moved));
        });
    }

    /**
     * Hands a failure that stopped a teleport to the future the teleport was started with, with the cause
     * a caller logs.
     *
     * <p>A failure arriving once the future already holds an outcome - a caller that handed in a
     * completed future - would otherwise leave no trace at all: no message, no {@code showError}, no
     * log. Such a failure is reported to the player here instead. One the future accepts is left to
     * whoever observes the future, so the same failure is never reported twice.</p>
     *
     * @param teleportee the user whose teleport failed; their source is where the failure is reported
     * @param future the future the teleport was started with
     * @param throwable what stopped the teleport
     */
    private void failTeleport(final IUser teleportee, final CompletableFuture<Boolean> future, final Throwable throwable) {
        if (!future.completeExceptionally(throwable)) {
            ess.showError(teleportee.getSource(), throwable, "\\ teleport");
        }
    }

    /**
     * Applies the cooldown and answers a block the way the teleport contract answers a refusal: the
     * future completes {@code false}, and the teleportee is told how long is left because this is the
     * only place that knows.
     *
     * <p>{@link #cooldown(boolean, CompletableFuture)} keeps carrying the reason as a failure, because
     * the warmup timer re-checks the cooldown through {@link #cooldown(boolean)} and reports that
     * reason itself. A teleport a caller asked for is a normal refusal rather than an error, so it is
     * not handed on as one.</p>
     *
     * @param check whether this only checks, as a warmup does, instead of recording the teleport
     * @param future the future the teleport was started with
     * @return true when the cooldown blocked the teleport, in which case the future is already answered
     */
    private boolean cooldownRefused(final boolean check, final CompletableFuture<Boolean> future) {
        final CompletableFuture<Boolean> refusal = new CompletableFuture<>();
        final long cooldownBefore = this.teleportOwner.getLastTeleportTimestamp();
        if (!this.cooldown(check, refusal)) {
            // The cooldown passed and, for a real teleport (not a warmup's check), stamped the timestamp. A teleport
            // the server refuses after this point did not happen, so put the timestamp the stamp replaced back when
            // this teleport's future reports the move did not happen - the same rule the /back point already follows,
            // written only once the teleport actually happened. `stamped` guards against a newer teleport's stamp
            // landing between this one and its refusal: the restore only fires when the current value is still ours.
            if (!check && future != null) {
                final long stamped = this.teleportOwner.getLastTeleportTimestamp();
                future.whenComplete((moved, failure) -> {
                    if (failure != null || !Boolean.TRUE.equals(moved)) {
                        restoreCooldownIfUnchanged(cooldownBefore, stamped);
                    }
                });
            }
            return false;
        }
        refusal.handle((allowed, failure) -> {
            if (failure instanceof TranslatableException) {
                final TranslatableException reason = (TranslatableException) failure;
                this.teleportOwner.sendTl(reason.getTlKey(), reason.getArgs());
            } else if (failure != null) {
                this.ess.getLogger().log(Level.WARNING, "A teleport cooldown refused a teleport without a reason to give the player", failure);
            }
            return null;
        });
        future.complete(false);
        return true;
    }

    /**
     * Puts the cooldown stamp back to {@code before} when this teleport was refused, but only if the current stamp is
     * still {@code stamped} - a newer teleport may have stamped in between, and its cooldown must survive. When the
     * stamp did not move ({@code stamped == before}, a cooldown-disabled server that still ran the check) there is
     * nothing to restore and the user file is not written. The write touches player state and the user file, so it
     * runs on the primary thread (in the next tick when the future completed off it), matching how the {@code /back}
     * point is written only for a move that happened.
     *
     * @param before the timestamp the refused teleport's stamp replaced
     * @param stamped the timestamp the refused teleport stamped, to compare-and-set against
     */
    void restoreCooldownIfUnchanged(final long before, final long stamped) {
        final Runnable restore = () -> {
            if (stamped != before && this.teleportOwner.getLastTeleportTimestamp() == stamped) {
                this.teleportOwner.setLastTeleportTimestamp(before);
            }
        };
        if (Bukkit.isPrimaryThread()) {
            restore.run();
        } else {
            this.ess.scheduleSyncDelayedTask(restore);
        }
    }

    /**
     * Charges for a teleport that happened, once its future says it did.
     *
     * <p>A refused or failed teleport costs nothing, so the money is taken only from a completion that
     * reports the player moved. A charge that fails on a teleport that did happen is reported to the
     * payer, because the future it used to travel through has already answered {@code true}.</p>
     *
     * @param charge what to take, or null when the teleport is free
     * @param payer the user to charge
     * @param future the future the teleport was started with
     */
    private void chargeOnSuccess(final Trade charge, final IUser payer, final CompletableFuture<Boolean> future) {
        if (charge == null) {
            return;
        }
        future.whenComplete((success, failure) -> {
            if (failure != null || !Boolean.TRUE.equals(success)) {
                return;
            }
            try {
                charge.charge(payer);
            } catch (final ChargeException ex) {
                this.ess.showError(payer.getSource(), ex, "\\ teleport");
            }
        });
    }

    @Override
    public void teleport(final Location loc, final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        teleport(teleportOwner, new LocationTarget(loc), chargeFor, cause, future);
    }

    @Override
    public void teleport(final Player entity, final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        teleportOwner.sendTl("teleportToPlayer", entity.getDisplayName());
        teleport(teleportOwner, new PlayerTarget(entity), chargeFor, cause, future);
    }

    @Override
    public void teleportPlayer(final IUser otherUser, final Location loc, final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        teleport(otherUser, new LocationTarget(loc), chargeFor, cause, future);
    }

    @Override
    public void teleportPlayer(final IUser otherUser, final Player entity, final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        final ITarget target = new PlayerTarget(entity);
        teleport(otherUser, target, chargeFor, cause, future);
        future.thenAccept(success -> {
            if (success) {
                otherUser.sendTl("teleporting", target.getLocation().getWorld().getName(), target.getLocation().getBlockX(), target.getLocation().getBlockY(), target.getLocation().getBlockZ());
                teleportOwner.sendTl("teleporting", target.getLocation().getWorld().getName(), target.getLocation().getBlockX(), target.getLocation().getBlockY(), target.getLocation().getBlockZ());
            }
        });
    }

    private void teleport(final IUser teleportee, final ITarget target, final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        double delay = ess.getSettings().getTeleportDelay();

        final TeleportWarmupEvent event = new TeleportWarmupEvent(teleportee, cause, target, delay);
        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            future.complete(false);
            return;
        }
        delay = event.getDelay();

        Trade cashCharge = chargeFor;

        if (chargeFor != null) {
            chargeFor.isAffordableFor(teleportOwner, future);
            if (future.isCompletedExceptionally()) {
                return;
            }

            //This code is to make sure that commandcosts are checked in the initial world, and not in the resulting world.
            if (!chargeFor.getCommandCost(teleportOwner).equals(BigDecimal.ZERO)) {
                //By converting a command cost to a regular cost, the command cost permission isn't checked when executing the charge after teleport.
                cashCharge = new Trade(chargeFor.getCommandCost(teleportOwner), ess);
            }
        }

        if (this.cooldownRefused(true, future)) {
            return;
        }
        if (delay <= 0 || this.teleportOwner.isAuthorized("essence.teleport.timer.bypass") || teleportee.isAuthorized("essence.teleport.timer.bypass")) {
            if (this.cooldownRefused(false, future)) {
                return;
            }
            this.nowAsync(teleportee, target, cause, future);
            this.chargeOnSuccess(cashCharge, this.teleportOwner, future);
            return;
        }

        cancel(false);
        warnUser(teleportee, delay);
        initTimer((long) (delay * 1000.0), teleportee, target, cashCharge, cause, false, future);
    }

    private void teleportOther(final IUser teleporter, final IUser teleportee, final ITarget target, final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        double delay = ess.getSettings().getTeleportDelay();

        final TeleportWarmupEvent event = new TeleportWarmupEvent(teleporter, teleportee, cause, target, delay);
        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            future.complete(false);
            return;
        }
        delay = event.getDelay();

        Trade cashCharge = chargeFor;

        if (teleporter != null && chargeFor != null) {
            chargeFor.isAffordableFor(teleporter, future);
            if (future.isCompletedExceptionally()) {
                return;
            }

            //This code is to make sure that commandcosts are checked in the initial world, and not in the resulting world.
            if (!chargeFor.getCommandCost(teleporter).equals(BigDecimal.ZERO)) {
                //By converting a command cost to a regular cost, the command cost permission isn't checked when executing the charge after teleport.
                cashCharge = new Trade(chargeFor.getCommandCost(teleporter), ess);
            }
        }

        if (this.cooldownRefused(true, future)) {
            return;
        }
        if (delay <= 0 || teleporter == null
            || teleporter.isAuthorized("essence.teleport.timer.bypass")
            || this.teleportOwner.isAuthorized("essence.teleport.timer.bypass")
            || teleportee.isAuthorized("essence.teleport.timer.bypass")) {
            if (this.cooldownRefused(false, future)) {
                return;
            }

            this.nowAsync(teleportee, target, cause, future);
            if (teleporter != null) {
                this.chargeOnSuccess(cashCharge, teleporter, future);
            }
            return;
        }

        cancel(false);
        warnUser(teleportee, delay);
        initTimer((long) (delay * 1000.0), teleportee, target, cashCharge, cause, false, future);
    }

    @Override
    public void respawn(final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        double delay = ess.getSettings().getTeleportDelay();

        final TeleportWarmupEvent event = new TeleportWarmupEvent(teleportOwner, cause, null, delay);
        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            future.complete(false);
            return;
        }
        delay = event.getDelay();

        if (chargeFor != null) {
            chargeFor.isAffordableFor(teleportOwner, future);
            if (future.isCompletedExceptionally()) {
                return;
            }
        }
        if (this.cooldownRefused(true, future)) {
            return;
        }
        if (delay <= 0 || this.teleportOwner.isAuthorized("essence.teleport.timer.bypass")) {
            if (this.cooldownRefused(false, future)) {
                return;
            }
            this.respawnNow(this.teleportOwner, cause, future);
            this.chargeOnSuccess(chargeFor, this.teleportOwner, future);
            return;
        }

        cancel(false);
        warnUser(teleportOwner, delay);
        initTimer((long) (delay * 1000.0), teleportOwner, null, chargeFor, cause, true, future);
    }

    void respawnNow(final IUser teleportee, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        final Player player = teleportee.getBase();
        PaperLib.getBedSpawnLocationAsync(player, true).thenAccept(location -> {
            if (location != null) {
                nowAsync(teleportee, new LocationTarget(location), cause, future);
            } else {
                if (ess.getSettings().isDebug()) {
                    ess.getLogger().info("Could not find bed spawn, forcing respawn event.");
                }
                final PlayerRespawnEvent pre = new PlayerRespawnEvent(player, player.getWorld().getSpawnLocation(), false);
                ess.getServer().getPluginManager().callEvent(pre);
                nowAsync(teleportee, new LocationTarget(pre.getRespawnLocation()), cause, future);
            }
        }).exceptionally(th -> {
            failTeleport(teleportee, future, th);
            return null;
        });
    }

    @Override
    public void warp(final IUser otherUser, String warp, final Trade chargeFor, final TeleportCause cause, final CompletableFuture<Boolean> future) {
        final UserWarpEvent event = new UserWarpEvent(otherUser, warp, chargeFor);
        Bukkit.getServer().getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            future.complete(false);
            return;
        }

        warp = event.getWarp();
        final Location loc;
        try {
            loc = ess.getWarps().getWarp(warp);
        } catch (final WarpNotFoundException e) {
            future.completeExceptionally(e);
            return;
        }
        final String finalWarp = warp;
        future.thenAccept(success -> {
            if (success) {
                otherUser.sendTl("warpingTo", finalWarp, loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                if (!otherUser.equals(teleportOwner)) {
                    teleportOwner.sendTl("warpingTo", finalWarp, loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
                }
            }
        });
        teleport(otherUser, new LocationTarget(loc), chargeFor, cause, future);
    }

    @Override
    public void back(final Trade chargeFor, final CompletableFuture<Boolean> future) {
        back(teleportOwner, chargeFor, future);
    }

    @Override
    public void back(final IUser teleporter, final Trade chargeFor, final CompletableFuture<Boolean> future) {
        tpType = TeleportType.BACK;
        final Location loc = teleportOwner.getLastLocation();
        teleportOwner.sendTl("backUsageMsg", loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        teleportOther(teleporter, teleportOwner, new LocationTarget(loc), chargeFor, TeleportCause.COMMAND, future);
    }

    @Override
    public void back(final CompletableFuture<Boolean> future) {
        nowAsync(teleportOwner, new LocationTarget(teleportOwner.getLastLocation()), TeleportCause.COMMAND, future);
    }

    public TeleportType getTpType() {
        return this.tpType;
    }

    public void setTpType(final TeleportType tpType) {
        this.tpType = tpType;
    }

    //If we need to cancelTimer a pending teleportPlayer call this method
    private void cancel(final boolean notifyUser) {
        if (timedTeleport != null) {
            timedTeleport.cancelTimer(notifyUser);
            timedTeleport = null;
        }
    }

    private void initTimer(final long delay, final IUser teleportUser, final ITarget target, final Trade chargeFor, final TeleportCause cause, final boolean respawn, CompletableFuture<Boolean> future) {
        timedTeleport = new AsyncTimedTeleport(teleportOwner, ess, this, delay, future, teleportUser, target, chargeFor, cause, respawn);
    }

    public enum TeleportType {
        TPA,
        BACK,
        NORMAL
    }
}
