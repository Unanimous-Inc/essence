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
package dev.essence.core.modules;

import org.spongepowered.configurate.CommentedConfigurationNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The module registry: which modules exist, which commands each one owns, and which are switched on right now.
 *
 * <p>The registry is the single place a disabled module is recognised. Its enabled state is read from the
 * {@code modules:} section of {@code config.yml} on every config load, so a module that is off at enable never
 * answers, and a toggle applied with {@code /essence reload} is in force from that reload on. A module with no entry
 * in the file is enabled, so an older config that predates a module keeps the behaviour it had.</p>
 */
public final class ModuleRegistry {

    private final Map<String, FeatureModule> modules = new LinkedHashMap<>();
    private final Map<String, String> commandOwners = new HashMap<>();
    private final Set<String> enabled = new LinkedHashSet<>();

    public ModuleRegistry() {
        for (final CoreModule module : CoreModule.values()) {
            this.register(module);
        }
    }

    /**
     * Registers a module and the commands it owns.
     *
     * <p>A new feature module joins by calling this with its descriptor; the commands it lists then follow the
     * {@code modules.<id>.enabled} toggle the same way the built-in ones do.</p>
     *
     * @param module the module to register
     * @throws IllegalArgumentException when the id or one of the commands is already owned by another module
     */
    public void register(final FeatureModule module) {
        final String id = module.id();
        if (this.modules.containsKey(id)) {
            throw new IllegalArgumentException("module " + id + " is already registered");
        }
        for (final String command : module.commands()) {
            final String key = command.toLowerCase(Locale.ENGLISH);
            final String existing = this.commandOwners.get(key);
            if (existing != null) {
                throw new IllegalArgumentException("command " + command + " is already owned by module " + existing);
            }
            this.commandOwners.put(key, id);
        }
        this.modules.put(id, module);
        this.enabled.add(id);
    }

    /**
     * Reads {@code modules.<id>.enabled} for every registered module from a loaded config root.
     *
     * <p>A missing entry leaves the module enabled. A value that is present but not a boolean is reported and leaves
     * the module enabled too: the default is the behaviour the server had before the module existed, and a typo
     * switching a feature off by accident is worse than a warning line.</p>
     *
     * @param root the config root the values are read from, or null to leave every module enabled
     */
    public void load(final CommentedConfigurationNode root) {
        this.enabled.clear();
        for (final FeatureModule module : this.modules.values()) {
            if (root == null) {
                this.enabled.add(module.id());
                continue;
            }
            final CommentedConfigurationNode node = root.node("modules", module.id(), "enabled");
            final Object raw = node.raw();
            if (raw == null) {
                this.enabled.add(module.id());
                continue;
            }
            if (!(raw instanceof Boolean)) {
                Logger.getLogger("Essence").log(Level.WARNING, "config.yml: 'modules." + module.id()
                        + ".enabled' should be true or false but is '" + raw + "'; that value is ignored and the module"
                        + " stays enabled");
                this.enabled.add(module.id());
                continue;
            }
            if (((Boolean) raw).booleanValue()) {
                this.enabled.add(module.id());
            }
        }
    }

    /**
     * Whether a module id is switched on.
     *
     * @param id the module id
     * @return true when the module is enabled, or when the id names no registered module
     */
    public boolean isEnabled(final String id) {
        return !this.modules.containsKey(id) || this.enabled.contains(id);
    }

    /**
     * Whether a module is switched on.
     *
     * @param module the module
     * @return true when the module is enabled
     */
    public boolean isEnabled(final FeatureModule module) {
        return this.enabled.contains(module.id());
    }

    /**
     * The module that owns a command, or null when no module declares it.
     *
     * @param command the command name, in any case
     * @return the owning module id, or null
     */
    public String commandOwner(final String command) {
        if (command == null) {
            return null;
        }
        return this.commandOwners.get(command.toLowerCase(Locale.ENGLISH));
    }

    /**
     * Whether a command may run: true when no module owns it, or when its module is enabled.
     *
     * @param command the command name, in any case
     * @return true when the command is available
     */
    public boolean isCommandEnabled(final String command) {
        return this.isEnabled(this.commandOwner(command));
    }

    /**
     * Every command whose owning module is off, lowercased, as the dispatcher and help list look them up.
     *
     * @return the unavailable command names
     */
    public Set<String> disabledCommands() {
        final Set<String> disabled = new LinkedHashSet<>();
        for (final Map.Entry<String, String> entry : this.commandOwners.entrySet()) {
            if (!this.enabled.contains(entry.getValue())) {
                disabled.add(entry.getKey());
            }
        }
        return disabled;
    }

    /**
     * Every registered module, in declaration order.
     *
     * @return the modules
     */
    public List<FeatureModule> modules() {
        return Collections.unmodifiableList(new ArrayList<>(this.modules.values()));
    }

    /**
     * The ids of the modules switched on right now.
     *
     * @return the enabled module ids
     */
    public Set<String> enabledIds() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(this.enabled));
    }
}
