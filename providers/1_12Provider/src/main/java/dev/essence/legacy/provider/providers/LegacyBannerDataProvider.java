package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.BannerDataProvider;
import dev.essence.providers.ProviderData;
import org.bukkit.DyeColor;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;

@ProviderData(description = "Legacy Banner Meta Provider")
public class LegacyBannerDataProvider implements BannerDataProvider {
    @Override
    public DyeColor getBaseColor(ItemStack stack) {
        final BannerMeta bannerMeta = (BannerMeta) stack.getItemMeta();
        return bannerMeta.getBaseColor();
    }

    @Override
    public void setBaseColor(ItemStack stack, DyeColor color) {
        final BannerMeta bannerMeta = (BannerMeta) stack.getItemMeta();
        bannerMeta.setBaseColor(color);
        stack.setItemMeta(bannerMeta);
    }
}
