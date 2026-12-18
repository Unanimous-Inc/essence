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
package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.perm.IPermissionsHandler;
import dev.essence.core.perm.PermissionsHandler;
import org.bukkit.entity.Player;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Swaps the permission backend the plugin asks, so a case can pin the exact node a command checks.
 *
 * <p>Bukkit's {@code PermissibleBase} lowercases the node on both sides, so {@code essence.warps.MARKET} is granted
 * by an attachment of {@code essence.warps.market} and a node built from a typed argument is granted anyway. An
 * operator's permission plugin that keys on the node string does not do that, and it is that behaviour the per-warp
 * node has to survive: under the lowering handler a test of the stored spelling would pass without the fix.
 * {@link #exactWarpNodes(String...)} answers {@code essence.warps.} nodes by their exact spelling and holds
 * everything else, so the per-warp gate stays the only thing a case can trip over.</p>
 */
final class PermissionBackends {

    private PermissionBackends() {
    }

    /**
     * The backend the plugin's permission handler currently asks.
     *
     * @param ess the plugin whose handler to read
     * @return the backend every permission check goes through
     */
    static IPermissionsHandler backend(final Essence ess) {
        try {
            final Field field = PermissionsHandler.class.getDeclaredField("handler");
            field.setAccessible(true);
            return (IPermissionsHandler) field.get(ess.getPermissionsHandler());
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("PermissionsHandler no longer holds its backend in a handler field, so a case cannot pin the node a command checks", ex);
        }
    }

    /**
     * Makes {@code backend} the one every permission check goes through.
     *
     * @param ess the plugin whose handler to swap
     * @param backend the backend to ask from now on
     */
    static void use(final Essence ess, final IPermissionsHandler backend) {
        try {
            final Field field = PermissionsHandler.class.getDeclaredField("handler");
            field.setAccessible(true);
            field.set(ess.getPermissionsHandler(), backend);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("PermissionsHandler no longer holds its backend in a handler field, so a case cannot pin the node a command checks", ex);
        }
    }

    /**
     * A backend that holds the given {@code essence.warps.} nodes under exactly the spelling it was handed, plus every
     * node outside that family.
     *
     * @param granted the per-warp nodes the sender holds
     * @return the backend
     */
    static IPermissionsHandler exactWarpNodes(final String... granted) {
        return exactNodes("essence.warps.", granted);
    }

    /**
     * A backend that holds the given {@code essence.warp.overwrite.} nodes under exactly the spelling it was handed,
     * plus every node outside that family.
     *
     * @param granted the overwrite nodes the sender holds
     * @return the backend
     */
    static IPermissionsHandler exactOverwriteNodes(final String... granted) {
        return exactNodes("essence.warp.overwrite.", granted);
    }

    private static IPermissionsHandler exactNodes(final String family, final String... granted) {
        final List<String> nodes = Arrays.asList(granted);
        final IPermissionsHandler backend = mock(IPermissionsHandler.class);
        when(backend.hasPermission(any(Player.class), anyString())).thenAnswer(invocation -> holds(family, nodes, invocation.getArgument(1)));
        when(backend.hasPermissionCached(any(Player.class), anyString())).thenAnswer(invocation -> holds(family, nodes, invocation.getArgument(1)));
        when(backend.isPermissionSet(any(Player.class), anyString())).thenAnswer(invocation -> holds(family, nodes, invocation.getArgument(1)));
        return backend;
    }

    private static boolean holds(final String family, final List<String> granted, final String node) {
        return !node.startsWith(family) || granted.contains(node);
    }
}
