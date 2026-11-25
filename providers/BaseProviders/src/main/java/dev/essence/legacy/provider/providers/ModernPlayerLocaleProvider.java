package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.PlayerLocaleProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.entity.Player;

@ProviderData(description = "1.12.2+ Player Locale Provider", weight = 1)
public class ModernPlayerLocaleProvider implements PlayerLocaleProvider {
    @Override
    public String getLocale(Player player) {
        return player.getLocale();
    }

    @ProviderTest
    public static boolean test() {
        try {
            Player.class.getDeclaredMethod("getLocale");
            return true;
        } catch (final NoSuchMethodException ignored) {
            return false;
        }
    }
}
