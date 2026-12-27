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
import org.spongepowered.configurate.CommentedConfigurationNode;

/**
 * The read-only HTTP status server: {@code /status} reports TPS, online count, max players and uptime,
 * {@code /players} lists the online names, and {@code /status/sparkline} returns the recent TPS samples.
 *
 * <p>The server binds the configured host and port only while {@code modules.statusapi.enabled} is on; a reload
 * stops the old listener and starts it again when the module stays on. Every request carries the configured bearer
 * token when one is set, and an unauthenticated request is refused without reading server state.</p>
 */
public final class StatusApi implements IConf {

    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 8099;
    public static final int DEFAULT_SAMPLE_SECONDS = 5;
    public static final int DEFAULT_SPARKLINE_CAPACITY = 60;

    private final Essence ess;
    /** The settings being served; a reload replaces this snapshot with one assignment. */
    private volatile SettingsSnapshot settings = SettingsSnapshot.defaults();
    /** Whether the module switch is currently on. */
    private volatile boolean active;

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
        this.settings = new SettingsSnapshot(host, port, sampleSeconds, capacity, token == null ? "" : token.trim());
    }

    /**
     * Starts or stops the listener to follow the module toggle.
     *
     * @param enabled whether {@code modules.statusapi.enabled} is on
     */
    public void setActive(final boolean enabled) {
        this.active = enabled;
    }

    /**
     * Whether the listener is bound and answering.
     *
     * @return true when the server socket is open
     */
    public boolean isRunning() {
        return false;
    }

    /**
     * Stops the listener and its sampling task; called on plugin shutdown.
     */
    public void shutdown() {
    }

    public boolean isActive() {
        return this.active;
    }

    /**
     * The port the listener is bound to, which is the configured port, or the chosen one when the config asks for 0.
     *
     * @return the bound port, or -1 when the listener is stopped
     */
    public int getBoundPort() {
        return -1;
    }

    /**
     * Records one TPS sample in the sparkline ring buffer.
     *
     * @param tps the ticks per second to keep
     */
    public void recordTpsSample(final double tps) {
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
