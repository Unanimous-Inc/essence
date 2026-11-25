package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.TileEntityProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.Chunk;
import org.bukkit.block.BlockState;

@ProviderData(description = "Paper 1.13+ Tile Entity Provider", weight = 1)
public class PaperTileEntityProvider implements TileEntityProvider {
    @Override
    public BlockState[] getTileEntities(Chunk chunk) {
        return chunk.getTileEntities(false);
    }

    @ProviderTest
    public static boolean test() {
        try {
            Chunk.class.getDeclaredMethod("getTileEntities", boolean.class);
            return true;
        } catch (final NoSuchMethodException ignored) {
            return false;
        }
    }
}
