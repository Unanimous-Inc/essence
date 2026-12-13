package dev.essence.core.protect;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.Material;
import org.bukkit.plugin.PluginManager;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * World protection, formerly the EssenceProtect addon.
 */
public class Protect implements IProtect, IConf {
    private final Essence ess;
    private final Map<ProtectConfig, Boolean> settingsBoolean = new EnumMap<>(ProtectConfig.class);
    private final Map<ProtectConfig, String> settingsString = new EnumMap<>(ProtectConfig.class);
    private final Map<ProtectConfig, List<Material>> settingsList = new EnumMap<>(ProtectConfig.class);

    public Protect(final Essence ess) {
        this.ess = ess;
        this.reloadConfig();
    }

    public void registerListeners(final PluginManager pm) {
        pm.registerEvents(new EssenceProtectBlockListener(this), ess);
        pm.registerEvents(new EssenceProtectEntityListener(this), ess);

        if (VersionUtil.getServerBukkitVersion().isHigherThan(VersionUtil.v1_13_2_R01)) {
            pm.registerEvents(new EssenceProtectEntityListener_1_13_2_R1(this), ess);
        }
        if (VersionUtil.getServerBukkitVersion().isHigherThan(VersionUtil.v1_14_R01)) {
            pm.registerEvents(new EssenceProtectEntityListener_1_14_R1(this), ess);
        }
        if (VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_16_1_R01)) {
            pm.registerEvents(new EssenceProtectBlockListener_1_16_R1(this), ess);
        }
        if (VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_21_3_R01)) {
            pm.registerEvents(new EssenceProtectEntityListener_1_21_3_R1(this), ess);
        }

        pm.registerEvents(new EssenceProtectWeatherListener(this), ess);
    }

    @Override
    public void reloadConfig() {
        for (final ProtectConfig protectConfig : ProtectConfig.values()) {
            if (protectConfig.isList()) {
                this.settingsList.put(protectConfig, ess.getSettings().getProtectList(protectConfig.getConfigName()));
            } else if (protectConfig.isString()) {
                this.settingsString.put(protectConfig, ess.getSettings().getProtectString(protectConfig.getConfigName()));
            } else {
                this.settingsBoolean.put(protectConfig, ess.getSettings().getProtectBoolean(protectConfig.getConfigName(), protectConfig.getDefaultValueBoolean()));
            }
        }
    }

    @Override
    public Essence getEssence() {
        return ess;
    }

    @Override
    public Map<ProtectConfig, Boolean> getSettingsBoolean() {
        return this.settingsBoolean;
    }

    @Override
    public Map<ProtectConfig, String> getSettingsString() {
        return this.settingsString;
    }

    @Override
    public Map<ProtectConfig, List<Material>> getSettingsList() {
        return this.settingsList;
    }

    @Override
    public boolean getSettingBool(final ProtectConfig protectConfig) {
        final Boolean bool = this.settingsBoolean.get(protectConfig);
        return bool == null ? protectConfig.getDefaultValueBoolean() : bool;
    }

    @Override
    public String getSettingString(final ProtectConfig protectConfig) {
        final String str = this.settingsString.get(protectConfig);
        return str == null ? protectConfig.getDefaultValueString() : str;
    }
}
