package dev.essence.core;

import dev.essence.core.economy.EconomyLayer;
import dev.essence.core.economy.EconomyLayers;
import dev.essence.legacy.api.IEssence;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.event.server.PluginEnableEvent;

import java.util.logging.Level;

public class EssencePluginListener implements Listener, IConf {
    private final transient IEssence ess;

    public EssencePluginListener(final IEssence ess) {
        this.ess = ess;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginEnable(final PluginEnableEvent event) {
        if (event.getPlugin().getName().equals("EssenceChat")) {
            ess.getSettings().setEssenceChatActive(true);
        }
        ess.getPermissionsHandler().setUseSuperperms(ess.getSettings().useBukkitPermissions());
        ess.getPermissionsHandler().checkPermissions();
        ess.getAlternativeCommandsHandler().addPlugin(event.getPlugin());
        if (EconomyLayers.isServerStarted()) {
            final EconomyLayer layer = EconomyLayers.onPluginEnable(event.getPlugin());
            if (layer != null) {
                ess.getLogger().log(Level.INFO, "Essence found a compatible payment resolution method: " + layer.getName() + " (v" + layer.getPluginVersion() + ")!");
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPluginDisable(final PluginDisableEvent event) {
        if (event.getPlugin().getName().equals("EssenceChat")) {
            ess.getSettings().setEssenceChatActive(false);
        }
        ess.getPermissionsHandler().checkPermissions();
        ess.getAlternativeCommandsHandler().removePlugin(event.getPlugin());
        if (EconomyLayers.onPluginDisable(event.getPlugin())) {
            final EconomyLayer layer = EconomyLayers.getSelectedLayer();
            if (layer != null) {
                ess.getLogger().log(Level.INFO, "Essence found a new compatible payment resolution method: " + layer.getName() + " (v" + layer.getPluginVersion() + ")!");
            } else {
                ess.getLogger().log(Level.INFO, "Active payment resolution method has been disabled! Falling back to Essence' default payment resolution system!");
            }
        }
    }

    @Override
    public void reloadConfig() {
    }
}
