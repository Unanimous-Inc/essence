package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.SpawnerBlockProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.block.CreatureSpawner;

@ProviderData(description = "1.12+ Spawner Block Provider", weight = 1)
public class BukkitSpawnerBlockProvider implements SpawnerBlockProvider {
    @Override
    public void setMaxSpawnDelay(final CreatureSpawner spawner, final int delay) {
        spawner.setMaxSpawnDelay(delay);
    }

    @Override
    public void setMinSpawnDelay(final CreatureSpawner spawner, final int delay) {
        spawner.setMinSpawnDelay(delay);
    }

    @ProviderTest
    public static boolean test() {
        try {
            CreatureSpawner.class.getMethod("setMaxSpawnDelay", int.class);
            return true;
        } catch (final NoSuchMethodException ignored) {
            return false;
        }
    }
}
