package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.PlayerLocaleProvider;
import dev.essence.providers.ProviderData;
import org.bukkit.entity.Player;

@ProviderData(description = "Legacy Player Locale Provider")
public class LegacyPlayerLocaleProvider implements PlayerLocaleProvider {
    @Override
    public String getLocale(Player player) {
        try {
            return player.spigot().getLocale();
        } catch (final Throwable ignored) {
            // CraftBukkit "compatability"
            return null;
        }
    }
}
