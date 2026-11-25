package dev.essence.legacy.provider;

import dev.essence.providers.NullableProvider;
import org.bukkit.Material;

@NullableProvider
public interface MaterialTagProvider extends Provider {
    boolean tagExists(String tagName);

    boolean isTagged(String tagName, Material material);
}
