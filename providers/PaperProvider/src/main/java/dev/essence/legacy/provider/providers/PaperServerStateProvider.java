package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.ServerStateProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.Bukkit;

@ProviderData(description = "Paper Server State Provider", weight = 1)
public class PaperServerStateProvider implements ServerStateProvider {
    @Override
    public boolean isStopping() {
        return Bukkit.isStopping();
    }

    @ProviderTest
    public static boolean test() {
        try {
            Bukkit.class.getDeclaredMethod("isStopping");
            return true;
        } catch (final NoSuchMethodException ignored) {
            return false;
        }
    }
}
