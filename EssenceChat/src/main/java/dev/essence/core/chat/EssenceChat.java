package dev.essence.core.chat;

import dev.essence.core.Essence;
import dev.essence.core.EssenceLogger;
import dev.essence.core.chat.processing.ChatHandler;
import dev.essence.core.chat.processing.PaperChatHandler;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.utils.VersionUtil;
import dev.essence.legacy.api.IEssence;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class EssenceChat extends JavaPlugin {
    private transient IEssence ess;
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

        if (VersionUtil.getServerBukkitVersion().isHigherThanOrEqualTo(VersionUtil.v1_16_5_R01) && VersionUtil.isPaper() && ess.getSettings().isUsePaperChatEvent()) {
            final PaperChatHandler paperHandler = new PaperChatHandler((Essence) ess, this);
            paperHandler.registerListeners();
        } else {
            final ChatHandler legacyHandler = new ChatHandler((Essence) ess, this);
            legacyHandler.registerListeners();
        }

        if (metrics == null) {
            metrics = new MetricsWrapper(this, 3814, false);
        }
    }

    @Override
    public boolean onCommand(final CommandSender sender, final Command command, final String commandLabel, final String[] args) {
        metrics.markCommand(command.getName(), true);
        return ess.onCommandEssence(sender, command, commandLabel, args, EssenceChat.class.getClassLoader(), "dev.essence.core.chat.Command", "essence.", null);
    }
}
