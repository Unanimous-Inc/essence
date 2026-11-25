package dev.essence.legacy.provider.providers;

import dev.essence.legacy.provider.SerializationProvider;
import dev.essence.providers.ProviderData;
import dev.essence.providers.ProviderTest;
import org.bukkit.inventory.ItemStack;

@ProviderData(description = "Paper Serialization Provider")
public class PaperSerializationProvider implements SerializationProvider {

    @Override
    public byte[] serializeItem(ItemStack stack) {
        return stack.serializeAsBytes();
    }

    @Override
    public ItemStack deserializeItem(byte[] bytes) {
        return ItemStack.deserializeBytes(bytes);
    }

    @ProviderTest
    public static boolean test() {
        try {
            ItemStack.class.getDeclaredMethod("serializeAsBytes");
            return true;
        } catch (final NoSuchMethodException ignored) {
            return false;
        }
    }
}
