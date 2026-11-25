package dev.essence.legacy.provider;

import dev.essence.providers.NullableProvider;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;

@NullableProvider
public interface BiomeKeyProvider extends Provider {
    NamespacedKey getBiomeKey(Block block);
}
