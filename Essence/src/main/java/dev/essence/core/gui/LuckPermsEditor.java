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
package dev.essence.core.gui;

import dev.essence.core.Essence;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Writes permissions through LuckPerms's own API, when LuckPerms is installed.
 *
 * <p>Nothing of LuckPerms is on this plugin's compile path: the API is looked up through the LuckPerms plugin's own
 * class loader and driven reflectively, so a server without LuckPerms compiles, loads and runs exactly as before. The
 * plugin is the only writer - Essence stores no permission of its own and never touches another plugin's files.</p>
 */
final class LuckPermsEditor implements PermissionEditor {

    private static final String PLUGIN_NAME = "LuckPerms";
    private static final String PROVIDER_TYPE = "net.luckperms.api.LuckPermsProvider";
    private static final String API_TYPE = "net.luckperms.api.LuckPerms";
    private static final String USER_MANAGER_TYPE = "net.luckperms.api.model.user.UserManager";
    private static final String USER_TYPE = "net.luckperms.api.model.user.User";
    private static final String NODE_TYPE = "net.luckperms.api.node.Node";
    private static final String NODE_BUILDER_TYPE = "net.luckperms.api.node.NodeBuilder";
    private static final String NODE_MAP_TYPE = "net.luckperms.api.node.NodeMap";

    private final Essence ess;

    LuckPermsEditor(final Essence ess) {
        this.ess = ess;
    }

    @Override
    public String pluginName() {
        return PLUGIN_NAME;
    }

    @Override
    public boolean isAvailable() {
        return this.api() != null;
    }

    /** The API, or null when the plugin is absent or answers with something that is not its own provider. */
    private Object api() {
        final Plugin plugin = Bukkit.getPluginManager().getPlugin(PLUGIN_NAME);
        if (plugin == null) {
            return null;
        }
        try {
            final Class<?> provider = Class.forName(PROVIDER_TYPE, true, plugin.getClass().getClassLoader());
            return provider.getMethod("get").invoke(null);
        } catch (final ReflectiveOperationException | LinkageError absent) {
            return null;
        }
    }

    @Override
    public void setPermission(final String target, final String node, final boolean value, final Runnable afterWrite) {
        final Object api = this.api();
        if (api == null) {
            this.finish(afterWrite);
            return;
        }
        try {
            final ClassLoader loader = api.getClass().getClassLoader();
            final Class<?> apiType = Class.forName(API_TYPE, true, loader);
            final Class<?> userManagerType = Class.forName(USER_MANAGER_TYPE, true, loader);
            final Class<?> userType = Class.forName(USER_TYPE, true, loader);
            final Class<?> nodeType = Class.forName(NODE_TYPE, true, loader);
            final Class<?> builderType = Class.forName(NODE_BUILDER_TYPE, true, loader);
            final Class<?> nodeMapType = Class.forName(NODE_MAP_TYPE, true, loader);

            final Object userManager = apiType.getMethod("getUserManager").invoke(api);
            final Object user = userManagerType.getMethod("getUser", String.class).invoke(userManager, target);
            if (user == null) {
                this.ess.getLogger().log(Level.WARNING,
                        PLUGIN_NAME + " has no loaded user for " + target + ", so " + node + " was not written");
                this.finish(afterWrite);
                return;
            }

            // The node is built the same way to add and to remove, so the removal matches what a grant would have
            // written rather than a node of a different shape.
            final Object builder = nodeType.getMethod("builder", String.class).invoke(null, node);
            final Object granted = builderType.getMethod("value", boolean.class).invoke(builder, Boolean.valueOf(true));
            final Object built = builderType.getMethod("build").invoke(granted);
            final Object data = userType.getMethod("data").invoke(user);
            final String mutation = value ? "add" : "remove";
            final Method write = nodeMapType.getMethod(mutation, nodeType);
            write.invoke(data, built);

            final Object saved = userManagerType.getMethod("saveUser", userType).invoke(userManager, user);
            final Player online = Bukkit.getPlayerExact(target);
            if (online != null) {
                online.recalculatePermissions();
            }
            if (saved instanceof CompletableFuture) {
                ((CompletableFuture<?>) saved).whenComplete((ignored, error) -> this.finish(afterWrite));
            } else {
                this.finish(afterWrite);
            }
        } catch (final ReflectiveOperationException | LinkageError failed) {
            this.ess.getLogger().log(Level.WARNING,
                    PLUGIN_NAME + " did not accept the change to " + node + " for " + target, failed);
            this.finish(afterWrite);
        }
    }

    /** The caller's continuation, always back on the server thread. */
    private void finish(final Runnable afterWrite) {
        if (afterWrite == null) {
            return;
        }
        if (Bukkit.isPrimaryThread()) {
            afterWrite.run();
        } else {
            Bukkit.getScheduler().runTask(this.ess, afterWrite);
        }
    }
}
