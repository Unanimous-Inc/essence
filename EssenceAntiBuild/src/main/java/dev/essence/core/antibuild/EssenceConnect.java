package dev.essence.core.antibuild;

import dev.essence.core.IConf;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.legacy.api.IEssence;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

class EssenceConnect {
    private final transient IEssence ess;
    private final transient IAntiBuild protect;

    EssenceConnect(final Plugin essPlugin, final Plugin essProtect) {
        if (!essProtect.getDescription().getVersion().equals(essPlugin.getDescription().getVersion())) {
            essProtect.getLogger().log(Level.WARNING, AdventureUtil.getAdventureFacet().miniToLegacy(tlLiteral("versionMismatchAll")));
        }
        ess = (IEssence) essPlugin;
        protect = (IAntiBuild) essProtect;
        final AntiBuildReloader pr = new AntiBuildReloader();
        pr.reloadConfig();
        ess.addReloadListener(pr);
    }

    IEssence getEssence() {
        return ess;
    }

    void alert(final User user, final String item, final String tlKey) {
        final Location loc = user.getLocation();
        protect.getLogger().log(Level.WARNING, AdventureUtil.getAdventureFacet().miniToLegacy(tlLiteral("alertFormat", user.getName(), tlLiteral(tlKey), item, loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ())));
        for (final Player p : ess.getServer().getOnlinePlayers()) {
            final User alertUser = ess.getUser(p);
            if (alertUser.isAuthorized("essence.protect.alerts")) {
                alertUser.sendTl("alertFormat", user.getName(), alertUser.playerTl(tlKey), item, loc.getWorld().getName() + "," + loc.getBlockX() + "," + loc.getBlockY() + "," + loc.getBlockZ());
            }
        }
    }

    private class AntiBuildReloader implements IConf {
        @Override
        public void reloadConfig() {
            for (final AntiBuildConfig protectConfig : AntiBuildConfig.values()) {
                if (protectConfig.isList()) {
                    protect.getSettingsList().put(protectConfig, ess.getSettings().getProtectList(protectConfig.getConfigName()));
                } else {
                    protect.getSettingsBoolean().put(protectConfig, ess.getSettings().getProtectBoolean(protectConfig.getConfigName(), protectConfig.getDefaultValueBoolean()));
                }

            }

        }
    }
}
