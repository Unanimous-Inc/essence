package dev.essence.legacy.nms.refl.providers;

import dev.essence.legacy.nms.refl.SpawnEggRefl;
import dev.essence.legacy.provider.SpawnEggProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;

@ProviderData(description = "1.9-1.12.2 Spawn Egg Provider", weight = 1)
public class ReflSpawnEggProvider implements SpawnEggProvider {

    @Override
    public ItemStack createEggItem(final EntityType type) throws IllegalArgumentException {
        try {
            return new SpawnEggRefl(type).toItemStack();
        } catch (final Exception e) {
            throw new IllegalArgumentException(e.getMessage(), e.getCause());
        }
    }

    @Override
    public EntityType getSpawnedType(final ItemStack eggItem) throws IllegalArgumentException {
        try {
            return SpawnEggRefl.fromItemStack(eggItem).getSpawnedType();
        } catch (final Exception e) {
            throw new IllegalArgumentException(e.getMessage(), e.getCause());
        }
    }

    @ProviderTest
    public static boolean test() {
        try {
            // There isn't a real good way to test this, but we can check if the Shulker class exists.
            Class.forName("org.bukkit.entity.Shulker");
            return true;
        } catch (final Throwable ignored) {
            return false;
        }
    }
}
