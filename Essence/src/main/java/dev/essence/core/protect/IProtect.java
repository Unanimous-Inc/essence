package dev.essence.core.protect;

import dev.essence.core.Essence;
import org.bukkit.Material;

import java.util.List;
import java.util.Map;

public interface IProtect {
    boolean getSettingBool(ProtectConfig protectConfig);

    String getSettingString(ProtectConfig protectConfig);

    Essence getEssence();

    Map<ProtectConfig, Boolean> getSettingsBoolean();

    Map<ProtectConfig, String> getSettingsString();

    Map<ProtectConfig, List<Material>> getSettingsList();
}
