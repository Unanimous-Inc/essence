package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.TileEntityProvider;
import dev.essence.providers.ProviderData;
import org.bukkit.Chunk;
import org.bukkit.block.BlockState;

@ProviderData(description = "Bukkit Tile Entity Provider")
public class BukkitTileEntityProvider implements TileEntityProvider {
    @Override
    public BlockState[] getTileEntities(Chunk chunk) {
        return chunk.getTileEntities();
    }
}
