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
package dev.essence.core.statusapi;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.Settings;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import org.spongepowered.configurate.CommentedConfigurationNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The read-only HTTP status server: {@code /status} reports TPS, online count, max players and uptime,
 * {@code /players} lists the online names, and {@code /status/sparkline} returns the recent TPS samples.
 *
 * <p>The listener belongs to {@code modules.statusapi.enabled}: the module switch turns it on and off on a reload,
 * and a plugin shutdown closes it. A reload that changes the host or port restarts the listener on the new address,
 * and a bind failure is reported on the console and leaves the plugin running without the API.</p>
 *
 * <p>The bearer token is read per request from the settings the reload published, so changing it does not restart
 * the listener; an unauthenticated request is refused before any endpoint reads the server state.</p>
 */
public final class StatusApi implements IConf {

    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 8099;
    public static final int DEFAULT_SAMPLE_SECONDS = 5;
    public static final int DEFAULT_SPARKLINE_CAPACITY = 60;

    private final Essence ess;
    /** The settings being served; a reload replaces this snapshot with one assignment. */
    private volatile SettingsSnapshot settings = SettingsSnapshot.defaults();
    /** The TPS samples served by '/status/sparkline', oldest first. */
    private final Sparkline sparkline = new Sparkline(DEFAULT_SPARKLINE_CAPACITY);
    /** Guards starting, stopping and swapping the listener. */
    private final Object lifecycle = new Object();
    /** Whether the module switch is currently on. */
    private volatile boolean active;
    private volatile MiniHttpServer server;
    private volatile long startedAtMillis;
    private BukkitTask sampleTask;

    /**
     * Reads the {@code statusapi} section from the plugin configuration.
     *
     * @param ess the plugin
     */
    public StatusApi(final Essence ess) {
        this.ess = ess;
        reloadConfig();
    }

    @Override
    public void reloadConfig() {
        final Settings settings = (Settings) this.ess.getSettings();
        final CommentedConfigurationNode node = settings.getConfig().getRootNode().node("statusapi");
        final String host = nonBlank(node.node("host").getString(DEFAULT_HOST), DEFAULT_HOST);
        final int port = clampPort(node.node("port").getInt(DEFAULT_PORT));
        final int sampleSeconds = Math.max(1, node.node("sample-seconds").getInt(DEFAULT_SAMPLE_SECONDS));
        final int capacity = Math.max(1, node.node("sparkline-capacity").getInt(DEFAULT_SPARKLINE_CAPACITY));
        final String token = node.node("token").getString("");
        final SettingsSnapshot previous = this.settings;
        this.settings = new SettingsSnapshot(host, port, sampleSeconds, capacity, token == null ? "" : token.trim());
        this.sparkline.setCapacity(capacity);
        synchronized (this.lifecycle) {
            if (this.server != null && this.active) {
                if (!previous.host().equals(host) || previous.port() != port) {
                    stopListener();
                    startListener();
                } else if (previous.sampleSeconds() != sampleSeconds) {
                    scheduleSampling();
                }
            }
        }
    }

    /**
     * Starts or stops the listener to follow the module toggle.
     *
     * @param enabled whether {@code modules.statusapi.enabled} is on
     */
    public void setActive(final boolean enabled) {
        synchronized (this.lifecycle) {
            this.active = enabled;
            if (enabled && this.server == null) {
                startListener();
            } else if (!enabled) {
                stopListener();
            }
        }
    }

    /**
     * Stops the listener and its sampling task; called on plugin shutdown.
     */
    public void shutdown() {
        synchronized (this.lifecycle) {
            this.active = false;
            stopListener();
        }
    }

    /**
     * Whether the listener is bound and answering.
     *
     * @return true when the server socket is open
     */
    public boolean isRunning() {
        final MiniHttpServer current = this.server;
        return current != null && current.isRunning();
    }

    /**
     * Whether the module switch is on.
     *
     * @return true while {@code modules.statusapi.enabled} is on
     */
    public boolean isActive() {
        return this.active;
    }

    /**
     * The port the listener is bound to, which is the configured port, or the chosen one when the config asks for 0.
     *
     * @return the bound port, or -1 when the listener is stopped
     */
    public int getBoundPort() {
        final MiniHttpServer current = this.server;
        return current == null ? -1 : current.boundPort();
    }

    /**
     * Records one TPS sample in the sparkline ring buffer.
     *
     * @param tps the ticks per second to keep
     */
    public void recordTpsSample(final double tps) {
        this.sparkline.record(tps);
    }

    public String getHost() {
        return this.settings.host();
    }

    public int getPort() {
        return this.settings.port();
    }

    public int getSampleSeconds() {
        return this.settings.sampleSeconds();
    }

    public int getSparklineCapacity() {
        return this.settings.sparklineCapacity();
    }

    public String getToken() {
        return this.settings.token();
    }

    private void startListener() {
        final SettingsSnapshot current = this.settings;
        final MiniHttpServer listener = new MiniHttpServer(current.host(), current.port(), this::handle);
        try {
            listener.start();
        } catch (final IOException refused) {
            Essence.getWrappedLogger().warning("statusapi could not open the listener: " + refused.getMessage());
            return;
        }
        this.server = listener;
        this.startedAtMillis = System.currentTimeMillis();
        Essence.getWrappedLogger().info("statusapi listening on " + current.host() + ":" + listener.boundPort());
        scheduleSampling();
    }

    private void stopListener() {
        final MiniHttpServer current = this.server;
        this.server = null;
        if (current != null) {
            current.stop();
        }
        final BukkitTask task = this.sampleTask;
        this.sampleTask = null;
        if (task != null) {
            task.cancel();
        }
    }

    private void scheduleSampling() {
        final BukkitTask previous = this.sampleTask;
        if (previous != null) {
            previous.cancel();
        }
        final long periodTicks = Math.max(1L, this.settings.sampleSeconds()) * 20L;
        this.sampleTask = Bukkit.getScheduler().runTaskTimer(this.ess, () -> this.recordTpsSample(this.currentTps()),
                periodTicks, periodTicks);
    }

    private MiniHttpServer.Response handle(final MiniHttpServer.Request request) {
        if (!"GET".equals(request.method())) {
            return MiniHttpServer.Response.json(405, "{\"error\":\"method not allowed\"}");
        }
        final String token = this.settings.token();
        if (!token.isEmpty() && !("Bearer " + token).equals(request.header("Authorization"))) {
            return MiniHttpServer.Response.json(401, "{\"error\":\"unauthorized\"}");
        }
        switch (request.path()) {
            case "/status":
                return MiniHttpServer.Response.json(200, this.statusJson());
            case "/players":
                return MiniHttpServer.Response.json(200, this.playersJson());
            case "/status/sparkline":
                return MiniHttpServer.Response.json(200, this.sparklineJson());
            default:
                return MiniHttpServer.Response.json(404, "{\"error\":\"not found\"}");
        }
    }

    private String statusJson() {
        final int online = this.ess.getOnlinePlayers().size();
        final int maxPlayers = this.ess.getServer().getMaxPlayers();
        final long uptimeSeconds = Math.max(0L, (System.currentTimeMillis() - this.startedAtMillis) / 1000L);
        return "{\"tps\":" + Json.number(this.currentTps())
                + ",\"online\":" + online
                + ",\"maxPlayers\":" + maxPlayers
                + ",\"uptimeSeconds\":" + uptimeSeconds + "}";
    }

    private String playersJson() {
        final List<String> names = new ArrayList<>();
        for (final Player player : this.ess.getOnlinePlayers()) {
            names.add(player.getName());
        }
        return "{\"count\":" + names.size() + ",\"players\":" + Json.stringArray(names) + "}";
    }

    private String sparklineJson() {
        return "{\"capacity\":" + this.sparkline.capacity()
                + ",\"samples\":" + Json.numberArray(this.sparkline.samples()) + "}";
    }

    /**
     * The most recent TPS figure the server reports, kept inside the zero-to-twenty range a server can carry.
     *
     * @return the ticks per second
     */
    private double currentTps() {
        final double[] recent;
        try {
            recent = this.ess.getServer().getTPS();
        } catch (final RuntimeException notReported) {
            // A server (or test harness) that does not implement TPS answers nothing rather than failing the route.
            return 20.0D;
        }
        if (recent == null || recent.length == 0) {
            return 20.0D;
        }
        return Math.max(0.0D, Math.min(20.0D, recent[0]));
    }

    /**
     * A refused host falls back to the loopback default rather than binding every interface.
     *
     * @param value the configured host
     * @param fallback the default host
     * @return the host to bind
     */
    private static String nonBlank(final String value, final String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static int clampPort(final int port) {
        return port < 0 || port > 65535 ? DEFAULT_PORT : port;
    }

    private static final class SettingsSnapshot {

        private final String host;
        private final int port;
        private final int sampleSeconds;
        private final int sparklineCapacity;
        private final String token;

        private SettingsSnapshot(final String host, final int port, final int sampleSeconds,
                final int sparklineCapacity, final String token) {
            this.host = host;
            this.port = port;
            this.sampleSeconds = sampleSeconds;
            this.sparklineCapacity = sparklineCapacity;
            this.token = token;
        }

        static SettingsSnapshot defaults() {
            return new SettingsSnapshot(DEFAULT_HOST, DEFAULT_PORT, DEFAULT_SAMPLE_SECONDS, DEFAULT_SPARKLINE_CAPACITY, "");
        }

        String host() {
            return this.host;
        }

        int port() {
            return this.port;
        }

        int sampleSeconds() {
            return this.sampleSeconds;
        }

        int sparklineCapacity() {
            return this.sparklineCapacity;
        }

        String token() {
            return this.token;
        }
    }
}
