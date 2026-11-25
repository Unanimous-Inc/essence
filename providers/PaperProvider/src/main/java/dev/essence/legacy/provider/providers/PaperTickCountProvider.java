package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.TickCountProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.Bukkit;

@ProviderData(description = "Paper Tick Count Provider")
public class PaperTickCountProvider implements TickCountProvider {
    @Override
    public int getTickCount() {
        return Bukkit.getCurrentTick();
    }

    @ProviderTest
    public static boolean test() {
        try {
            Bukkit.class.getDeclaredMethod("getCurrentTick");
            return true;
        } catch (final NoSuchMethodException ignored) {
            return false;
        }
    }
}
