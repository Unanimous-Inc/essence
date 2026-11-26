package dev.essence.core.geoip;

import dev.essence.core.EssenceLogger;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.legacy.api.IEssence;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;
import java.util.logging.Logger;

import static dev.essence.core.I18n.tlLiteral;

public class EssenceGeoIP extends JavaPlugin {

    private transient MetricsWrapper metrics = null;

    @Override
    public void onEnable() {
        EssenceLogger.updatePluginLogger(this);
        final PluginManager pm = getServer().getPluginManager();
        final IEssence ess = (IEssence) pm.getPlugin("Essence");
        if (!this.getDescription().getVersion().equals(ess.getDescription().getVersion())) {
            getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("versionMismatchAll")));
        }
        if (!ess.isEnabled()) {
            this.setEnabled(false);
            return;
        }

        Logger.getLogger(com.fasterxml.jackson.databind.ext.Java7Support.class.getName()).setLevel(Level.SEVERE);

        final EssenceGeoIPPlayerListener playerListener = new EssenceGeoIPPlayerListener(getDataFolder(), ess, this);
        pm.registerEvents(playerListener, this);

        getLogger().log(Level.INFO, "This product includes GeoLite2 data created by MaxMind, available from http://www.maxmind.com/.");

        if (metrics == null) {
            metrics = new MetricsWrapper(this, 3815, false);
        }
    }

}
