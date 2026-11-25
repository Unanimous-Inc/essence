package dev.essence.core.utils;

import org.bukkit.entity.Player;

/**
 * A state that can be either true, false or unset.
 *
 * @see dev.essence.core.perm.IPermissionsHandler#isPermissionSetExact(Player, String)
 */
public enum TriState {
    TRUE,
    FALSE,
    UNSET
}
