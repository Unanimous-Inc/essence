package dev.essence.core;

import dev.essence.legacy.api.IEssence;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class Backup implements Runnable {
    /**
     * How long a backup child process is given before it is stopped.
     *
     * `waitFor()` here had no deadline. A `tar` or `rsync` that never returned left
     * autosave off (this task had dispatched `save-off`), left {@link #getTaskLock()}
     * incomplete for the life of the process, and therefore left every later backup
     * refusing to start and shutdown waiting on a future that could not complete.
     * An hour is longer than a backup this command is configured for, and bounded.
     */
    private static final long BACKUP_CHILD_TIMEOUT_MINUTES = 60;

    private transient final Server server;
    private transient final IEssence ess;
    private final AtomicBoolean pendingShutdown = new AtomicBoolean(false);
    private transient boolean running = false;
    private transient long scheduledInterval = 0;
    private transient int taskId = -1;
    private transient boolean active = false;
    private transient CompletableFuture<Object> taskLock = null;

    public Backup(final IEssence ess) {
        this.ess = ess;
        server = ess.getServer();
        if (moduleEnabled() && (!ess.getOnlinePlayers().isEmpty() || ess.getSettings().isAlwaysRunBackup())) {
            ess.runTaskAsynchronously(this::startTask);
        }
    }

    public void onPlayerJoin() {
        if (!moduleEnabled()) {
            return;
        }
        startTask();
    }

    /**
     * Starts or stops the scheduled backup task with the {@code backup} module toggle.
     *
     * @param active whether the module is enabled
     */
    public void setTaskActive(final boolean active) {
        if (active) {
            applyReloadedInterval();
            return;
        }
        stopTask();
    }

    private boolean moduleEnabled() {
        return !(this.ess instanceof Essence)
                || ((Essence) this.ess).getModules().isEnabled(dev.essence.core.modules.CoreModule.BACKUP);
    }

    public synchronized void stopTask() {
        running = false;
        scheduledInterval = 0;
        if (taskId != -1) {
            server.getScheduler().cancelTask(taskId);
        }
        taskId = -1;
    }

    /**
     * Applies a reloaded {@code backup.interval}.
     *
     * <p>The cadence is handed to the scheduler once, when the task starts, so the reload's re-read of the settings
     * store cannot reach it: without this an operator who edits {@code backup.interval} and runs
     * {@code /essence reload} keeps the interval the task was started with, and a server that started with backups
     * off never starts them at all. A reload that leaves the interval alone leaves the task alone.</p>
     */
    public synchronized void applyReloadedInterval() {
        final long interval = ess.getSettings().getBackupInterval() * 1200; // minutes -> ticks
        if (interval == scheduledInterval) {
            return;
        }
        stopTask();
        if (interval >= 1200 && (!ess.getOnlinePlayers().isEmpty() || ess.getSettings().isAlwaysRunBackup())) {
            startTask();
        }
    }

    private synchronized void startTask() {
        if (!running) {
            final long interval = ess.getSettings().getBackupInterval() * 1200; // minutes -> ticks
            if (interval < 1200) {
                return;
            }
            taskId = ess.scheduleSyncRepeatingTask(this, interval, interval);
            scheduledInterval = interval;
            running = true;
        }
    }

    public CompletableFuture<Object> getTaskLock() {
        return taskLock;
    }

    public void setPendingShutdown(final boolean shutdown) {
        pendingShutdown.set(shutdown);
    }

    @Override
    public void run() {
        this.start();
    }

    /**
     * Starts a backup when none is running, and reports whether this call started one.
     *
     * @return true when this call started a backup, false when one was already in progress or none is configured
     */
    public boolean start() {
        return this.start(null);
    }

    /**
     * Starts a backup when none is running, and tells {@code requester} when the script cannot be launched.
     *
     * <p>The child process is built on a worker, so a script that cannot exec fails after the command has already
     * answered: the requester is the only party that believes a backup is running, and it is the one told otherwise.
     * Scheduled runs pass no requester and stay in the log.</p>
     *
     * @param requester the operator who asked for the backup, or null for a scheduled run
     * @return true when this call started a backup, false when one was already in progress or none is configured
     */
    public boolean start(final CommandSource requester) {
        if (active) {
            return false;
        }
        final String command = ess.getSettings().getBackupCommand();
        if (command == null || "".equals(command)) {
            return false;
        }
        active = true;
        taskLock = new CompletableFuture<>();
        if ("save-all".equalsIgnoreCase(command)) {
            final CommandSender cs = server.getConsoleSender();
            server.dispatchCommand(cs, "save-all");
            active = false;
            taskLock.complete(new Object());
            return true;
        }
        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("backupStarted")));
        final CommandSender cs = server.getConsoleSender();
        server.dispatchCommand(cs, "save-all");
        server.dispatchCommand(cs, "save-off");

        ess.runTaskAsynchronously(() -> {
            try {
                final ProcessBuilder childBuilder = new ProcessBuilder(command.split(" "));
                childBuilder.redirectErrorStream(true);
                childBuilder.directory(ess.getDataFolder().getParentFile().getParentFile());
                final Process child = childBuilder.start();
                ess.runTaskAsynchronously(() -> {
                    try {
                        try (final BufferedReader reader = new BufferedReader(new InputStreamReader(child.getInputStream()))) {
                            String line;
                            do {
                                line = reader.readLine();
                                if (line != null) {
                                    ess.getLogger().log(Level.INFO, line);
                                }
                            } while (line != null);
                        }
                    } catch (final IOException ex) {
                        ess.getLogger().log(Level.SEVERE, "An error occurred while reading backup child process", ex);
                    }
                });
                if (!child.waitFor(BACKUP_CHILD_TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                    child.destroyForcibly();
                    ess.getLogger().log(Level.SEVERE, "The backup command was still running after "
                            + BACKUP_CHILD_TIMEOUT_MINUTES + " minutes and was stopped, so autosave is being turned back on: "
                            + command);
                }
            } catch (final InterruptedException | IOException ex) {
                ess.getLogger().log(Level.SEVERE, "An error occurred while building the backup child process", ex);
                if (requester != null) {
                    final String reason = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                    ess.scheduleSyncDelayedTask(() -> requester.sendTl("backupStartFailed", reason));
                }
            } finally {
                class BackupEnableSaveTask implements Runnable {
                    @Override
                    public void run() {
                        server.dispatchCommand(cs, "save-on");
                        if (!ess.getSettings().isAlwaysRunBackup() && ess.getOnlinePlayers().isEmpty()) {
                            stopTask();
                        }
                        active = false;
                        taskLock.complete(new Object());
                        ess.getLogger().log(Level.INFO, ess.getAdventureFacet().miniToLegacy(tlLiteral("backupFinished")));
                    }
                }

                if (!pendingShutdown.get()) {
                    ess.scheduleSyncDelayedTask(new BackupEnableSaveTask());
                }
            }
        });
        return true;
    }
}
