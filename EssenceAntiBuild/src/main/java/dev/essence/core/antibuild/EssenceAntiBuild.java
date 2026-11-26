package dev.essence.core.antibuild;

import dev.essence.core.EssenceLogger;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.Material;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class EssenceAntiBuild extends JavaPlugin implements IAntiBuild {
    private final transient Map<AntiBuildConfig, Boolean> settingsBoolean = new EnumMap<>(AntiBuildConfig.class);
    private final transient Map<AntiBuildConfig, List<Material>> settingsList = new EnumMap<>(AntiBuildConfig.class);
    private transient EssenceConnect ess = null;
    private transient MetricsWrapper metrics = null;

    static String getNameForType(final Material type) {
        return type.toString().toLowerCase().replaceAll("_", " ");
    }

    @Override
    public void onEnable() {
        final PluginManager pm = this.getServer().getPluginManager();
        final Plugin essPlugin = pm.getPlugin("Essence");
        if (essPlugin == null || !essPlugin.isEnabled()) {
            return;
        }
        EssenceLogger.updatePluginLogger(this);
        ess = new EssenceConnect(essPlugin, this);

        final EssenceAntiBuildListener blockListener = new EssenceAntiBuildListener(this);
        pm.registerEvents(blockListener, this);

        if (metrics == null) {
            metrics = new MetricsWrapper(this, 3813, false);
        }
    }

    @Override
    public boolean checkProtectionItems(final AntiBuildConfig list, final Material mat) {
        final List<Material> itemList = settingsList.get(list);
        return itemList != null && !itemList.isEmpty() && itemList.contains(mat);
    }

    @Override
    public boolean checkProtectionItems(final AntiBuildConfig list, final String mat) {
        final List<String> protectList = ess.getEssence().getSettings().getProtectListRaw(list.getConfigName());
        return protectList != null && !protectList.isEmpty() && protectList.contains(mat);
    }

    @Override
    public EssenceConnect getEssenceConnect() {
        return ess;
    }

    @Override
    public Map<AntiBuildConfig, Boolean> getSettingsBoolean() {
        return settingsBoolean;
    }

    @Override
    public Map<AntiBuildConfig, List<Material>> getSettingsList() {
        return settingsList;
    }

    @Override
    public boolean getSettingBool(final AntiBuildConfig protectConfig) {
        final Boolean bool = settingsBoolean.get(protectConfig);
        return bool == null ? protectConfig.getDefaultValueBoolean() : bool;
    }
}
