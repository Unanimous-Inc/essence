package dev.essence.legacy.provider;

import org.bukkit.block.Block;

public interface BiomeNameProvider extends Provider {
    String getBiomeName(Block block);
}
