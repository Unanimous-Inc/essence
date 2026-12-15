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

    public ConfigurationSaveTask(final YamlConfigurationLoader loader, final Supplier<CommentedConfigurationNode> nodeSupplier, final BooleanSupplier writeAllowed, final AtomicInteger pendingWrites) {
        this.loader = loader;
        this.nodeSupplier = nodeSupplier;
        this.writeAllowed = writeAllowed;
        this.pendingWrites = pendingWrites;
    }

    @Override
    public void run() {
        if (this.pendingWrites.decrementAndGet() > 0) {
            return;
        }

        synchronized (this.loader) {
            // Checked under the file's own monitor, which a delete also holds: a delete that already ran has closed
            // the configuration and this write must not recreate the file it removed.
            if (!this.writeAllowed.getAsBoolean()) {
                return;
            }
            try {
                final CommentedConfigurationNode node = this.nodeSupplier.get();
                this.loader.save(node);
            } catch (ConfigurateException e) {
                Essence.getWrappedLogger().log(Level.SEVERE, e.getMessage(), e);
            }
        }
    }
}
