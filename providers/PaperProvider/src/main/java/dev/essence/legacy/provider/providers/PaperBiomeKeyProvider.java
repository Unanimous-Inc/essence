package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.BiomeKeyProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;

@ProviderData(description = "Paper Biome Key Provider")
public class PaperBiomeKeyProvider implements BiomeKeyProvider {
    @Override
    public NamespacedKey getBiomeKey(final Block block) {
        return block.getBiome().getKey();
    }

    @ProviderTest
    public static boolean test() {
        try {
            // Keeps this provider Paper-only as before; the biome lookup itself is plain Bukkit now.
            Class.forName("io.papermc.paper.text.PaperComponents");
            return Class.forName("org.bukkit.Keyed").isAssignableFrom(Block.class.getMethod("getBiome").getReturnType());
        } catch (final Throwable ignored) {
            return false;
        }
    }
}
