package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.WorldInfoProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.World;

@ProviderData(description = "1.17.1+ World Info Provider", weight = 2)
public class ModernDataWorldInfoProvider implements WorldInfoProvider {
    @Override
    public int getMaxHeight(World world) {
        return world.getMaxHeight();
    }

    @Override
    public int getLogicalHeight(World world) {
        return world.getLogicalHeight();
    }

    @Override
    public int getMinHeight(World world) {
        return world.getMinHeight();
    }

    @ProviderTest
    public static boolean test() {
        try {
            Class.forName("org.bukkit.generator.WorldInfo");
            return true;
        } catch (final ClassNotFoundException ignored) {
            return false;
        }
    }
}
