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
import dev.essence.core.Settings;
import dev.essence.core.User;
import dev.essence.core.economy.EconomyLayer;
import dev.essence.core.economy.EconomyLayers;
import org.bukkit.plugin.Plugin;

import java.math.BigDecimal;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Refreshes every gauge on the main thread.
 *
 * <p>bStats asks for chart data on its own thread, so the chart suppliers may
 * only read the atomics written here. This class is the single place that is
 * allowed to look at Bukkit state.</p>
 */
public final class MetricsSampler implements Runnable {

    private final Essence ess;
    private final MetricsRegistry registry;
    private final boolean includeScale;
    private final AtomicLong accounts = new AtomicLong();
    private final AtomicLong knownPlayers = new AtomicLong();
    private final AtomicLong peakPlayers = new AtomicLong();
    private final AtomicLong totalPlayerSamples = new AtomicLong();
    private final AtomicLong playerSamples = new AtomicLong();
    private final AtomicLong homesTotal = new AtomicLong();
    private final AtomicLong warpsTotal = new AtomicLong();
    private final AtomicLong kitsTotal = new AtomicLong();
    private final AtomicLong economyTotal = new AtomicLong();
    private final ConcurrentMap<String, Boolean> featureStates = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, Boolean> integrationStates = new ConcurrentHashMap<>();
    private volatile String modules = "core";
    private volatile String economyPlugin = "Essence";
    private volatile String economyBackend = "None";
    private volatile String permsPlugin = "Essence";
    private volatile String permsBackend = "None";
    private volatile String tpsBand = "unknown";
    private volatile long lastSampleTime;
    private volatile boolean knownPlayersSampled = false;

    /**
     * Creates a sampler and registers its read-only gauges.
     *
     * @param ess the plugin
     * @param registry the registry to feed
     * @param includeScale whether scale gauges may be sampled
     */
    public MetricsSampler(final Essence ess, final MetricsRegistry registry, final boolean includeScale) {
        this.ess = ess;
        this.registry = registry;
        this.includeScale = includeScale;
        this.registerGauges();
    }

    private void registerGauges() {
        this.registry.setGauge(MetricsCatalog.KEY_ACCOUNTS, this.accounts::get);
        this.registry.setGauge(MetricsCatalog.KEY_KNOWN_PLAYERS, this.knownPlayers::get);
        this.registry.setGauge(MetricsCatalog.KEY_PEAK_PLAYERS, this.peakPlayers::get);
        this.registry.setGauge(MetricsCatalog.KEY_AVG_PLAYERS, this::averagePlayers);
        this.registry.setGauge(MetricsCatalog.KEY_HOMES_TOTAL, this.homesTotal::get);
        this.registry.setGauge(MetricsCatalog.KEY_WARPS_TOTAL, this.warpsTotal::get);
        this.registry.setGauge(MetricsCatalog.KEY_KITS_TOTAL, this.kitsTotal::get);
        this.registry.setGauge(MetricsCatalog.KEY_ECONOMY_TOTAL, this.economyTotal::get);
        this.registry.setStringGauge(MetricsCatalog.KEY_MODULES, () -> this.modules);
        this.registry.setStringGauge(MetricsCatalog.KEY_ECONOMY_PLUGIN, () -> this.economyPlugin);
        this.registry.setStringGauge(MetricsCatalog.KEY_ECONOMY_BACKEND, () -> this.economyBackend);
        this.registry.setStringGauge(MetricsCatalog.KEY_PERMS_PLUGIN, () -> this.permsPlugin);
        this.registry.setStringGauge(MetricsCatalog.KEY_PERMS_BACKEND, () -> this.permsBackend);
        this.registry.setStringGauge(MetricsCatalog.KEY_TPS_BAND, () -> this.tpsBand);
        for (final String feature : MetricsCatalog.FEATURES) {
            this.registry.setStringGauge(MetricsCatalog.FEATURE_PREFIX + feature,
                    () -> this.featureStates.getOrDefault(feature, Boolean.FALSE) ? "enabled" : "disabled");
        }
        for (final String integration : MetricsCatalog.INTEGRATIONS) {
            this.registry.setStringGauge(MetricsCatalog.INTEGRATION_PREFIX + integration,
                    () -> this.integrationStates.getOrDefault(integration, Boolean.FALSE) ? "present" : "absent");
        }
    }

    @Override
    public void run() {
        this.sampleNow();
        this.sampleKnownPlayers();
    }

    /**
     * Takes one main-thread sample. Safe to call from a command as well.
     */
    public void sampleNow() {
        try {
            if (this.includeScale) {
                this.samplePlayers();
                this.accounts.set(this.ess.getUsers() == null ? 0L : this.ess.getUsers().getCachedCount());
                this.sampleTotals();
                this.warpsTotal.set(this.ess.getWarps() == null ? 0L : this.ess.getWarps().getCount());
                this.kitsTotal.set(this.ess.getKits() == null ? 0L : this.ess.getKits().getKitKeys().size());
            }
            this.modules = this.modules();
            this.sampleEconomy();
            this.samplePermissions();
            for (final String feature : MetricsCatalog.FEATURES) {
                this.featureStates.put(feature, this.computeFeature(feature));
            }
            for (final String integration : MetricsCatalog.INTEGRATIONS) {
                this.integrationStates.put(integration, this.computeIntegration(integration));
            }
            this.tpsBand = Buckets.tpsBand(this.ess.getTimer() == null ? Double.NaN : this.ess.getTimer().getAverageTPS());
            this.lastSampleTime = System.currentTimeMillis();
        } catch (final Throwable throwable) {
            // Sampling must never take the server down. The failed gauges simply
            // keep their previous values.
            this.ess.getLogger().warning("Could not refresh anonymous metrics gauges: "
                    + throwable.getClass().getName());
        }
    }

    /**
     * Samples the offline-player count once, on the first scheduled run.
     *
     * <p>{@code getOfflinePlayers()} scans the playerdata folder and has no cache,
     * so it must stay off the enable path: on 1.8.8 or a server with tens of
     * thousands of unique players it would stall startup for seconds and inflate
     * the startup-time chart. The scheduled task only starts once the server is up.</p>
     */
    private void sampleKnownPlayers() {
        if (this.knownPlayersSampled || Essence.TESTING) {
            return;
        }
        try {
            this.knownPlayers.set(this.ess.getServer().getOfflinePlayers().length);
        } catch (final Throwable ignored) {
            // A failed scan leaves the gauge at zero for this session.
        }
        this.knownPlayersSampled = true;
    }

    private void samplePlayers() {
        final int online = this.ess.getOnlinePlayers().size();
        this.peakPlayers.accumulateAndGet(online, Math::max);
        this.totalPlayerSamples.addAndGet(online);
        this.playerSamples.incrementAndGet();
    }

    private long averagePlayers() {
        final long samples = this.playerSamples.get();
        return samples == 0L ? 0L : this.totalPlayerSamples.get() / samples;
    }

    private void sampleTotals() {
        long homes = 0L;
        long money = 0L;
        if (this.ess.getUsers() != null) {
            for (final User user : this.ess.getUsers().getOnlineUserCache().values()) {
                try {
                    homes += user.getHomes().size();
                } catch (final Throwable ignored) {
                    // A user with unreadable data simply does not contribute.
                }
                try {
                    final BigDecimal balance = user.getMoney();
                    if (balance != null && balance.signum() > 0) {
                        money += balance.longValue();
                    }
                } catch (final Throwable ignored) {
                    // Never let an economy backend break sampling.
                }
            }
        }
        this.homesTotal.set(homes);
        this.economyTotal.set(money);
    }

    private void sampleEconomy() {
        final EconomyLayer layer = EconomyLayers.getSelectedLayer();
        if (layer == null) {
            this.economyPlugin = "Essence";
            this.economyBackend = "Essence";
        } else {
            this.economyPlugin = safeName(layer.getPluginName(), "Other");
            this.economyBackend = safeName(layer.getBackendName(), "Other");
        }
    }

    private void samplePermissions() {
        if (this.ess.getPermissionsHandler() == null) {
            this.permsPlugin = "Essence";
            this.permsBackend = "None";
            return;
        }
        this.permsPlugin = safeName(this.ess.getPermissionsHandler().getName(), "Other");
        this.permsBackend = safeName(this.ess.getPermissionsHandler().getBackendName(), "Other");
    }

    private String modules() {
        final boolean discord = this.ess.getServer().getPluginManager().isPluginEnabled("EssenceDiscord");
        final boolean xmpp = this.ess.getServer().getPluginManager().isPluginEnabled("EssenceXMPP");
        if (discord && xmpp) {
            return "core+discord+xmpp";
        }
        if (discord) {
            return "core+discord";
        }
        if (xmpp) {
            return "core+xmpp";
        }
        return "core";
    }

    private boolean computeFeature(final String feature) {
        final Settings settings = (Settings) this.ess.getSettings();
        if ("homes".equals(feature)) {
            return !settings.isCommandDisabled("home") && !settings.isCommandDisabled("sethome");
        }
        if ("warps".equals(feature)) {
            return !settings.isCommandDisabled("warp");
        }
        if ("kits".equals(feature)) {
            return !settings.isCommandDisabled("kit");
        }
        if ("economy".equals(feature)) {
            return !settings.isEcoDisabled();
        }
        if ("chat".equals(feature)) {
            return !settings.isCommandDisabled("msg");
        }
        if ("spawn".equals(feature)) {
            return !settings.isCommandDisabled("spawn");
        }
        if ("trade".equals(feature)) {
            return this.ess.getTrades() != null;
        }
        if ("bounty".equals(feature)) {
            return this.ess.getBounties() != null;
        }
        if ("discord-link".equals(feature)) {
            return this.ess.getServer().getPluginManager().isPluginEnabled("EssenceDiscord");
        }
        if ("geoip".equals(feature)) {
            return this.ess.getGeoIP() != null;
        }
        // Protect, anti-build and spawn listeners are bundled with the core plugin
        // and always registered when the plugin is enabled.
        return true;
    }

    private boolean computeIntegration(final String integration) {
        final Plugin plugin = this.ess.getServer().getPluginManager().getPlugin(integration);
        return plugin != null && plugin.isEnabled();
    }

    private static String safeName(final String value, final String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /**
     * The time of the last completed sample.
     *
     * @return epoch millis, or zero
     */
    public long getLastSampleTime() {
        return this.lastSampleTime;
    }
}
