package dev.essence.core.antibuild;

import dev.essence.core.Essence;
import dev.essence.core.IConf;
import dev.essence.core.User;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

/**
 * Build protection, formerly the EssenceAntiBuild addon.
 */
public class AntiBuild implements IAntiBuild, IConf {
    private final transient Essence ess;
    private final transient Map<AntiBuildConfig, Boolean> settingsBoolean = new EnumMap<>(AntiBuildConfig.class);
    private final transient Map<AntiBuildConfig, List<Material>> settingsList = new EnumMap<>(AntiBuildConfig.class);

    public AntiBuild(final Essence ess) {
        this.ess = ess;
        this.reloadConfig();
    }

    public void registerListeners(final PluginManager pm) {
        pm.registerEvents(new EssenceAntiBuildListener(this, ess), ess);
    }

    static String getNameForType(final Material type) {
        return type.toString().toLowerCase().replaceAll("_", " ");
    }

    @Override
    public void reloadConfig() {
        for (final AntiBuildConfig protectConfig : AntiBuildConfig.values()) {
            if (protectConfig.isList()) {
                this.settingsList.put(protectConfig, ess.getSettings().getProtectList(protectConfig.getConfigName()));
            } else {
                this.settingsBoolean.put(protectConfig, ess.getSettings().getProtectBoolean(protectConfig.getConfigName(), protectConfig.getDefaultValueBoolean()));
            }
        }
    }

    public void alert(final User user, final String item, final String tlKey) {
        final Location loc = user.getLocation();
        ess.getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("alertFormat", user.getName(), tlLiteral(tlKey), item, loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ())));
        for (final Player p : ess.getServer().getOnlinePlayers()) {
            final User alertUser = ess.getUser(p);
            if (alertUser.isAuthorized("essence.protect.alerts")) {
                alertUser.sendTl("alertFormat", user.getName(), alertUser.playerTl(tlKey), item, loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ());
            }
        }
    }

    @Override
    public Essence getEssence() {
        return ess;
    }

    @Override
    public boolean checkProtectionItems(final AntiBuildConfig list, final Material mat) {
        final List<Material> itemList = this.settingsList.get(list);
        return itemList != null && !itemList.isEmpty() && itemList.contains(mat);
    }

    @Override
    public boolean checkProtectionItems(final AntiBuildConfig list, final String mat) {
        final List<String> protectList = ess.getSettings().getProtectListRaw(list.getConfigName());
        return protectList != null && !protectList.isEmpty() && protectList.contains(mat);
    }

    @Override
    public Map<AntiBuildConfig, Boolean> getSettingsBoolean() {
        return this.settingsBoolean;
    }

    @Override
    public Map<AntiBuildConfig, List<Material>> getSettingsList() {
        return this.settingsList;
    }

    @Override
    public boolean getSettingBool(final AntiBuildConfig protectConfig) {
        final Boolean bool = this.settingsBoolean.get(protectConfig);
        return bool == null ? protectConfig.getDefaultValueBoolean() : bool;
    }
}
