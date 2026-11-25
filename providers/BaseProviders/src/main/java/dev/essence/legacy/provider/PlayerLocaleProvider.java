package dev.essence.legacy.provider;

import org.bukkit.entity.Player;

public interface PlayerLocaleProvider extends Provider {
    String getLocale(Player player);
}
