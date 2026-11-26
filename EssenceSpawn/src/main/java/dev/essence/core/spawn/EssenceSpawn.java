package dev.essence.core.spawn;

import dev.essence.core.EssenceLogger;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.legacy.api.IEssence;
import dev.essence.api.v2.events.AsyncUserDataLoadEvent;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;
import java.util.logging.Logger;

import static dev.essence.core.I18n.tlLiteral;

public class EssenceSpawn extends JavaPlugin implements IEssenceSpawn {
    private transient IEssence ess;
    private transient SpawnStorage spawns;
    private transient MetricsWrapper metrics = null;

    @Override
    public void onEnable() {
        EssenceLogger.updatePluginLogger(this);
        final PluginManager pluginManager = getServer().getPluginManager();
        ess = (IEssence) pluginManager.getPlugin("Essence");
        if (!this.getDescription().getVersion().equals(ess.getDescription().getVersion())) {
            getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("versionMismatchAll")));
        }
        if (!ess.isEnabled()) {
            this.setEnabled(false);
            return;
        }

        spawns = new SpawnStorage(ess);
        ess.addReloadListener(spawns);

        final EssenceSpawnPlayerListener playerListener = new EssenceSpawnPlayerListener(ess, spawns);

        final EventPriority respawnPriority = ess.getSettings().getRespawnPriority();
        if (respawnPriority != null) {
            pluginManager.registerEvent(PlayerRespawnEvent.class, playerListener, respawnPriority, (ll, event) ->
                ((EssenceSpawnPlayerListener) ll).onPlayerRespawn((PlayerRespawnEvent) event), this);
        }

        final EventPriority joinPriority = ess.getSettings().getSpawnJoinPriority();
        if (joinPriority != null) {
            // Listen on AsyncUserDataLoadEvent (fired after the core join flow) so we can reliably tell whether this is
            // a player's first join, instead of using Player#hasPlayedBefore() which doesn't since data is persisted during the configuration phase.
            // See https://github.com/Essence/Essence/issues/6466
            pluginManager.registerEvent(AsyncUserDataLoadEvent.class, playerListener, joinPriority, (ll, event) ->
                ((EssenceSpawnPlayerListener) ll).onUserDataLoad((AsyncUserDataLoadEvent) event), this);
        }

        if (metrics == null) {
            metrics = new MetricsWrapper(this, 3817, true);
        }
    }

    public static Logger getWrappedLogger() {
        try {
            return EssenceLogger.getLoggerProvider("EssenceSpawn");
        } catch (Throwable ignored) {
            // In case Essence isn't installed/loaded
            return Logger.getLogger("EssenceSpawn");
        }
    }

    @Override
    public void onDisable() {
    }

    @Override
    public boolean onCommand(final CommandSender sender, final Command command, final String commandLabel, final String[] args) {
        metrics.markCommand(command.getName(), true);
        return ess.onCommandEssence(sender, command, commandLabel, args, EssenceSpawn.class.getClassLoader(), "dev.essence.core.spawn.Command", "essence.", spawns);
    }

    @Override
    public void setSpawn(final Location loc, final String group) {
        if (group == null) {
            throw new IllegalArgumentException("Null group");
        }
        spawns.setSpawn(loc, group);
    }

    @Override
    public Location getSpawn(final String group) {
        if (group == null) {
            throw new IllegalArgumentException("Null group");
        }
        return spawns.getSpawn(group);
    }
}
