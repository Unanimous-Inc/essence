package dev.essence.core.antibuild;

import dev.essence.core.Essence;
import dev.essence.core.User;
import org.bukkit.Material;

import java.util.List;
import java.util.Map;

public interface IAntiBuild {
    boolean checkProtectionItems(AntiBuildConfig list, Material mat);

    boolean checkProtectionItems(AntiBuildConfig list, String mat);

    boolean getSettingBool(AntiBuildConfig protectConfig);

    void alert(User user, String item, String tlKey);

    Essence getEssence();

    Map<AntiBuildConfig, Boolean> getSettingsBoolean();

    Map<AntiBuildConfig, List<Material>> getSettingsList();
}
