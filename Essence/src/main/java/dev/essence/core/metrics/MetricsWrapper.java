/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.metrics;

import dev.essence.core.Essence;
import org.bstats.charts.CustomChart;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/**
 * Owns the anonymous analytics layer.
 *
 * <p>This class keeps the historical public API ({@link #markCommand} and
 * {@link #addCustomChart}) while delegating transport to a {@link MetricsSink}.
 * It never imports bStats' {@code Metrics} class.</p>
 */
public final class MetricsWrapper {

    /**
     * The bStats plugin id for the EssenceMC dashboard.
     *
     * <p>This is the project's own dashboard (owner ArtificialXDev), not an
     * upstream EssentialsX id. Zero would mean "never transmit".</p>
     */
    public static final int BSTATS_PLUGIN_ID = 36040;

    private static final long SAMPLE_PERIOD_TICKS = 20L * 30L;
    private static final String NOTICE = "Essence sends anonymous aggregate usage data via bStats. "
            + "Run /essence metrics preview to see exactly what is sent. Opt out in plugins/bStats/config.yml "
            + "or with metrics.enabled: false in Essence's config.yml.";

    private final JavaPlugin plugin;
    private final Essence ess;
    private final MetricsRegistry registry;
    private final MetricsSampler sampler;
    private final MetricsLogHandler logHandler;
    private final AtomicLong startupTimeMs = new AtomicLong();
    private final boolean includeCommands;
    private volatile MetricsSink sink;
    private volatile boolean enabled;

    /**
     * Creates the metrics layer using the plugin's own settings when it is the
     * core plugin.
     *
     * @param plugin the owning plugin
     * @param pluginId the bStats id, or zero to run without bStats
     * @param includeCommands whether command families may be counted
     */
    public MetricsWrapper(final JavaPlugin plugin, final int pluginId, final boolean includeCommands) {
        this(plugin, pluginId, includeCommands, plugin instanceof Essence ? (Essence) plugin : null);
    }

    /**
     * Creates the metrics layer.
     *
     * @param plugin the owning plugin
     * @param pluginId the bStats id, or zero to run without bStats
     * @param includeCommands whether command families may be counted
     * @param ess the core plugin, or null for an addon
     */
    public MetricsWrapper(final JavaPlugin plugin, final int pluginId, final boolean includeCommands, final Essence ess) {
        this.plugin = plugin;
        this.ess = ess;
        this.includeCommands = includeCommands
                && (ess == null || ((dev.essence.core.Settings) ess.getSettings()).isMetricsIncludeCommandUsage());
        this.registry = new MetricsRegistry();
        this.sampler = ess == null ? null : new MetricsSampler(ess, registry, ((dev.essence.core.Settings) ess.getSettings()).isMetricsIncludeScaleMetrics());
        this.logHandler = new MetricsLogHandler(registry);
        plugin.getLogger().addHandler(this.logHandler);
        this.registry.setGauge(MetricsCatalog.KEY_STARTUP_TIME, this.startupTimeMs::get);

        final boolean configured = ess == null || ((dev.essence.core.Settings) ess.getSettings()).isMetricsEnabled();
        this.enabled = configured && pluginId > 0 && !this.isBStatsGloballyDisabled();

        if (this.enabled && !Essence.TESTING) {
            this.sink = BStatsSink.create(plugin, pluginId);
            MetricsCatalog.register(this.sink, this.registry, () -> this.enabled);
            plugin.getLogger().info(NOTICE);
        } else {
            this.sink = null;
            if (pluginId <= 0 && !Essence.TESTING) {
                plugin.getLogger().warning("Anonymous analytics for " + plugin.getName()
                        + " are collected in memory but not transmitted: no bStats id is configured."
                        + (this.ess == null ? "" : " Run /essence metrics preview to see the payload."));
            }
        }

        if (this.sampler != null) {
            if (!Essence.TESTING) {
                this.sampler.sampleNow();
            }
            if (this.enabled && !Essence.TESTING) {
                plugin.getServer().getScheduler().runTaskTimer(plugin, this.sampler, SAMPLE_PERIOD_TICKS, SAMPLE_PERIOD_TICKS);
            }
        }
    }

    /**
     * The registry every feature writes to.
     *
     * @return the registry
     */
    public MetricsRegistry getRegistry() {
        return this.registry;
    }

    /**
     * The main-thread sampler, or null for addons.
     *
     * @return the sampler
     */
    public MetricsSampler getSampler() {
        return this.sampler;
    }

    /**
     * Whether analytics are currently enabled.
     *
     * @return true when charts may be sent
     */
    public boolean isEnabled() {
        return this.enabled;
    }

    /**
     * Enables or disables charts and persists the choice.
     *
     * <p>bStats base data is stopped on the next server restart; the custom
     * charts stop immediately.</p>
     *
     * @param enabled the new state
     */
    public void setEnabled(final boolean enabled) {
        this.enabled = enabled;
        if (this.ess != null) {
            ((dev.essence.core.Settings) this.ess.getSettings()).setMetricsEnabled(enabled);
        }
    }

    /**
     * Records how long startup took.
     *
     * @param millis elapsed milliseconds
     */
    public void recordStartupTime(final long millis) {
        this.startupTimeMs.set(Math.max(0L, millis));
    }

    /**
     * Marks a command as used. Only the command family is recorded.
     *
     * @param command the root command label
     * @param state true when the command ran
     */
    public void markCommand(final String command, final boolean state) {
        if (!state || !this.includeCommands) {
            return;
        }
        this.registry.increment(MetricsCatalog.COMMAND_FAMILY_PREFIX + MetricsCatalog.commandFamily(command));
    }

    /**
     * Adds a chart through the configured sink.
     *
     * @param chart the chart
     */
    public void addCustomChart(final CustomChart chart) {
        final MetricsSink current = this.sink;
        if (current != null && chart != null) {
            current.addChart("custom", chart);
        }
    }

    /**
     * Builds the exact chart values that would be sent.
     *
     * @return an immutable, sorted map
     */
    public Map<String, String> preview() {
        if (this.sampler != null) {
            this.sampler.sampleNow();
        }
        return MetricsCatalog.preview(this.registry);
    }

    /**
     * Whether the global bStats config has opted out.
     *
     * @return true when plugins/bStats/config.yml contains {@code enabled: false}
     */
    public boolean isBStatsGloballyDisabled() {
        final File dataFolder = this.plugin.getDataFolder();
        final File parent = dataFolder.getParentFile();
        if (parent == null) {
            return false;
        }
        final File config = new File(new File(parent, "bStats"), "config.yml");
        if (!config.isFile()) {
            return false;
        }
        try (BufferedReader reader = new BufferedReader(new FileReader(config))) {
            String line = reader.readLine();
            while (line != null) {
                final String trimmed = line.trim();
                if (trimmed.startsWith("enabled:")) {
                    return "false".equalsIgnoreCase(trimmed.substring("enabled:".length()).trim());
                }
                line = reader.readLine();
            }
        } catch (final IOException ignored) {
            // An unreadable bStats config means bStats itself will decide.
        }
        return false;
    }

    /**
     * The time of the last main-thread sample.
     *
     * @return epoch millis, or zero before the first sample
     */
    public long getLastSnapshotTime() {
        return this.sampler == null ? 0L : this.sampler.getLastSampleTime();
    }

    /**
     * A map of the chart ids that are part of the catalog.
     *
     * @return immutable chart ids
     */
    public Map<String, String> catalog() {
        return Collections.unmodifiableMap(MetricsCatalog.preview(new MetricsRegistry()));
    }

    /**
     * The logger used for metrics diagnostics.
     *
     * @return the plugin logger
     */
    public Logger getLogger() {
        return this.plugin.getLogger();
    }

    /**
     * Detaches the log handler. Called when the plugin is disabled.
     */
    public void shutdown() {
        this.plugin.getLogger().removeHandler(this.logHandler);
    }
}
