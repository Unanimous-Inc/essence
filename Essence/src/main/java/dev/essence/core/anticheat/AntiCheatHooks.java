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
package dev.essence.core.anticheat;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.config.EssenceConfiguration;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/**
 * The optional hooks into the common anti-cheat plugins.
 *
 * <p>Essence only soft-depends on these plugins, so none of their classes are compiled against. A hook is detected at
 * enable (and again on reload) by looking the plugin up in the server's plugin manager, and the registry reports what
 * was found. A server without any of them keeps working with every hook absent.</p>
 */
public final class AntiCheatHooks {

    /** The anti-cheat plugins looked for when the config lists none. */
    public static final List<String> DEFAULT_PLUGINS = Collections.unmodifiableList(Arrays.asList(
            "NoCheatPlus", "Matrix", "Vulcan", "Spartan", "AAC", "GrimAC", "Karhu", "Verus", "Reflex",
            "AntiCheatReloaded"));

    private final Essence ess;
    private volatile List<Hook> hooks = Collections.emptyList();

    /** One anti-cheat plugin the registry knows about. */
    public static final class Hook {

        private final String name;
        private final boolean hooked;
        private final String version;

        Hook(final String name, final boolean hooked, final String version) {
            this.name = name;
            this.hooked = hooked;
            this.version = version == null ? "" : version;
        }

        /** The plugin name as plugin.yml spells it. */
        public String getName() {
            return this.name;
        }

        /** Whether the plugin is installed and enabled right now. */
        public boolean isHooked() {
            return this.hooked;
        }

        /** The plugin's version, or an empty string when it is not installed. */
        public String getVersion() {
            return this.version;
        }
    }

    /**
     * Creates the registry for a plugin.
     *
     * @param ess the plugin
     */
    public AntiCheatHooks(final Essence ess) {
        this.ess = ess;
    }

    /**
     * Re-reads the configured plugin list and detects each plugin on the server.
     *
     * <p>Runs at enable and on every config reload. A hooked plugin is logged once at INFO so a server owner can see
     * which of the optional plugins were found.</p>
     */
    public void refresh() {
        final List<Hook> detected = new ArrayList<>();
        final List<String> configured = configuredPlugins();
        for (final String configuredName : configured) {
            if (configuredName == null || configuredName.trim().isEmpty()) {
                continue;
            }
            final String name = configuredName.trim();
            final Plugin plugin = Bukkit.getPluginManager().getPlugin(name);
            final boolean hooked = plugin != null && plugin.isEnabled();
            final String version = plugin == null || plugin.getDescription() == null
                    ? "" : plugin.getDescription().getVersion();
            detected.add(new Hook(name, hooked, version));
            if (hooked) {
                this.ess.getLogger().log(Level.INFO, "Anti-cheat hook detected: " + name
                        + (version.isEmpty() ? "" : " " + version));
            }
        }
        this.hooks = Collections.unmodifiableList(detected);
    }

    /** Whether the hook listener is switched on by {@code anticheat.hooks.enabled}. */
    public boolean isEnabled() {
        return config().getBoolean("anticheat.hooks.enabled", true);
    }

    /** Every configured anti-cheat plugin, hooked or not, in config order. */
    public List<Hook> hooks() {
        return this.hooks;
    }

    /** Only the anti-cheat plugins that are installed and enabled. */
    public List<Hook> hooked() {
        final List<Hook> result = new ArrayList<>();
        for (final Hook hook : this.hooks) {
            if (hook.isHooked()) {
                result.add(hook);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /** Whether a named plugin is hooked right now. */
    public boolean isHooked(final String name) {
        if (name == null) {
            return false;
        }
        for (final Hook hook : this.hooks) {
            if (hook.getName().equalsIgnoreCase(name)) {
                return hook.isHooked();
            }
        }
        return false;
    }

    private List<String> configuredPlugins() {
        final List<String> configured = config().getList("anticheat.hooks.plugins", String.class);
        if (configured == null || configured.isEmpty()) {
            return DEFAULT_PLUGINS;
        }
        return configured;
    }

    private EssenceConfiguration config() {
        return ((Settings) this.ess.getSettings()).getConfig();
    }
}
