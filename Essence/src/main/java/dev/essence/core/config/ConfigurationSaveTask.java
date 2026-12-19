package dev.essence.core.config;

import dev.essence.core.Essence;
import org.spongepowered.configurate.CommentedConfigurationNode;
import org.spongepowered.configurate.ConfigurateException;
import org.spongepowered.configurate.yaml.YamlConfigurationLoader;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;

public class ConfigurationSaveTask implements Runnable {
    private final YamlConfigurationLoader loader;
    private final Supplier<CommentedConfigurationNode> nodeSupplier;
    private final BooleanSupplier writeAllowed;
    private final AtomicInteger pendingWrites;
    private final Runnable onDone;

    /**
     * Kept for callers built against the jar this class shipped with: a plugin that constructs this task keeps working,
     * and it simply has no file record to release, which is what it had before the record existed.
     */
    public ConfigurationSaveTask(final YamlConfigurationLoader loader, final Supplier<CommentedConfigurationNode> nodeSupplier, final BooleanSupplier writeAllowed, final AtomicInteger pendingWrites) {
        this(loader, nodeSupplier, writeAllowed, pendingWrites, () -> {
        });
    }

    public ConfigurationSaveTask(final YamlConfigurationLoader loader, final Supplier<CommentedConfigurationNode> nodeSupplier, final BooleanSupplier writeAllowed, final AtomicInteger pendingWrites, final Runnable onDone) {
        this.loader = loader;
        this.nodeSupplier = nodeSupplier;
        this.writeAllowed = writeAllowed;
        this.pendingWrites = pendingWrites;
        this.onDone = onDone;
    }

    @Override
    public void run() {
        try {
            this.runUnderFileMonitor();
        } finally {
            // Runs whether the write happened, was coalesced into a later one, or was dropped by a closed configuration:
            // the file's queued count has to reach zero for the loads waiting on it to parse.
            this.onDone.run();
        }
    }

    private void runUnderFileMonitor() {
        synchronized (this.loader) {
            // The counter is decremented under the file's own monitor, which a load also holds while it parses the
            // file: a load that sees no pending write can then rely on the file not being replaced under it. Counting
            // outside the monitor left an interval where a write was still in flight but the counter already read
            // zero, and a reload in that interval read the file the write had not replaced yet.
            if (this.pendingWrites.decrementAndGet() > 0) {
                return;
            }

            // Checked under the file's own monitor, which a delete also holds: a delete that already ran has closed
            // the configuration and this write must not recreate the file it removed.
            if (!this.writeAllowed.getAsBoolean()) {
                return;
            }
            try {
                final CommentedConfigurationNode node = this.nodeSupplier.get();
                // A null node is a write that has nothing left to add: the file already holds a picture at least as
                // new as this task's, so writing this one would put the older picture back.
                if (node != null) {
                    this.loader.save(node);
                }
            } catch (ConfigurateException e) {
                Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            }
        }
    }
}
