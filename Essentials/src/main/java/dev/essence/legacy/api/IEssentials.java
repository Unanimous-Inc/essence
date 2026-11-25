package dev.essence.legacy.api;

import dev.essence.core.items.CustomItemResolver;

import java.util.Collection;

/**
 * This interface exposes certain extra methods implemented in the main class that are not implemented in {@link dev.essence.core.IEssentials}.
 * External plugins should use this class instead of {@link dev.essence.core.Essentials} or {@link dev.essence.core.IEssentials} where possible.
 */
public interface IEssentials extends dev.essence.core.IEssentials {

    /**
     * Get a list of players who are vanished.
     *
     * @return A list of players who are vanished
     */
    Collection<String> getVanishedPlayersNew();

    /**
     * Get the {@link CustomItemResolver} that is currently in use.
     *
     * <b>Note: external plugins should generally avoid using this. If you want to add custom items from your plugin,
     * you probably want to implement your own {@link dev.essence.legacy.api.IItemDb.ItemResolver}.</b>
     *
     * @return The custom item resolver
     */
    CustomItemResolver getCustomItemResolver();
}
