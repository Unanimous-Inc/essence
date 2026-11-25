package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.ItemUnbreakableProvider;
import dev.essence.providers.ProviderData;
import org.bukkit.inventory.meta.ItemMeta;

@ProviderData(description = "Legacy Item Unbreakable Provider")
public class LegacyItemUnbreakableProvider implements ItemUnbreakableProvider {
    @Override
    public void setUnbreakable(ItemMeta meta, boolean unbreakable) {
        meta.spigot().setUnbreakable(unbreakable);
    }
}
