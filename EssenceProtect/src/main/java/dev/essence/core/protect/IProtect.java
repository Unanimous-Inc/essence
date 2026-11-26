package dev.essence.core.protect;

import org.bukkit.Material;
import org.bukkit.plugin.Plugin;

import java.util.List;
import java.util.Map;

public interface IProtect extends Plugin {
    boolean getSettingBool(final ProtectConfig protectConfig);

    String getSettingString(final ProtectConfig protectConfig);

    EssenceConnect getEssenceConnect();

    Map<ProtectConfig, Boolean> getSettingsBoolean();

    Map<ProtectConfig, String> getSettingsString();

    Map<ProtectConfig, List<Material>> getSettingsList();
}
