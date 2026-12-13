package dev.essence.discord;

import dev.essence.core.EssenceLogger;
import dev.essence.core.IEssence;
import dev.essence.core.IEssenceModule;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.discord.interactions.InteractionControllerImpl;
import dev.essence.discordlink.DiscordLink;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import static dev.essence.core.I18n.tlLiteral;

public class EssenceDiscord extends JavaPlugin implements IEssenceModule {
    /**
     * bStats id for this addon.
     *
     * <p>TODO: a maintainer must supply a dedicated id. Zero means "do not report",
     * so the addon never sends data under the upstream EssentialsX ids.</p>
     */
    private static final int BSTATS_PLUGIN_ID = 0;
    private transient IEssence ess;
    private transient MetricsWrapper metrics = null;

    private JDADiscordService jda;
    private DiscordLink discordLink;
    private DiscordSettings settings;
    private boolean isPAPI = false;
    private boolean isEssenceChat = false;

    @Override
    public void onEnable() {
        EssenceLogger.updatePluginLogger(this);
        ess = (IEssence) getServer().getPluginManager().getPlugin("Essence");
        if (ess == null || !ess.isEnabled()) {
            setEnabled(false);
            return;
        }
        if (!getDescription().getVersion().equals(ess.getDescription().getVersion())) {
            getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("versionMismatchAll")));
        }

        // JDK-8274349 - Mitigation for a regression in Java 17 on 1 core systems which was fixed in 17.0.2
        final String[] javaVersion = System.getProperty("java.version").split("\\.");
        if (Runtime.getRuntime().availableProcessors() <= 1 && javaVersion[0].startsWith("17") && (javaVersion.length < 2 || (javaVersion[1].equals("0") && javaVersion[2].startsWith("1")))) {
            getLogger().log(Level.INFO, "Essence is mitigating JDK-8274349");
            System.setProperty("java.util.concurrent.ForkJoinPool.common.parallelism", "1");
        }

        isPAPI = getServer().getPluginManager().getPlugin("PlaceholderAPI") != null;

        // Chat handling now lives in the core plugin, so the Essence chat events are always available.
        isEssenceChat = true;

        settings = new DiscordSettings(this);
        ess.addReloadListener(settings);

        if (metrics == null) {
            metrics = new MetricsWrapper(this, BSTATS_PLUGIN_ID, false);
        }

        if (jda == null) {
            jda = new JDADiscordService(this);
            try {
                jda.startup();
                ess.scheduleSyncDelayedTask(() -> ((InteractionControllerImpl) jda.getInteractionController()).processBatchRegistration());
                // Account linking used to live in the EssenceDiscordLink plugin.
                discordLink = new DiscordLink(this, ess);
            } catch (Exception e) {
                getLogger().log(Level.SEVERE, ess.getAdventureFacet().miniToLegacy(tlLiteral("discordErrorLogin", e.getMessage())));
                if (ess.getSettings().isDebug()) {
                    e.printStackTrace();
                }
                jda.shutdown();
            }
        }
    }

    public static Logger getWrappedLogger() {
        try {
            return EssenceLogger.getLoggerProvider("EssenceDiscord");
        } catch (Throwable ignored) {
            // In case Essence isn't installed/loaded
            return Logger.getLogger("EssenceDiscord");
        }
    }

    public void onReload() {
        if (jda != null && !jda.isInvalidStartup()) {
            jda.updateListener();
            jda.updatePresence();
            jda.updatePrimaryChannel();
            jda.updateConsoleRelay();
            jda.updateTypesRelay();
        }
    }

    public boolean isInvalidStartup() {
        return jda != null && jda.isInvalidStartup();
    }

    public IEssence getEss() {
        return ess;
    }

    public DiscordSettings getSettings() {
        return settings;
    }

    public boolean isPAPI() {
        return isPAPI;
    }

    public boolean isEssenceChat() {
        return isEssenceChat;
    }

    @Override
    public void onDisable() {
        if (metrics != null) {
            metrics.shutdown();
        }
        if (discordLink != null) {
            discordLink.shutdown();
        }
        if (jda != null && !jda.isInvalidStartup()) {
            jda.shutdown();
        }
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        return ess.onCommandEssence(sender, command, label, args, EssenceDiscord.class.getClassLoader(), "dev.essence.discord.commands.Command",
                "essence.", getCommandModule(command.getName()));
    }

    @Nullable
    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        return ess.onTabCompleteEssence(sender, command, alias, args, EssenceDiscord.class.getClassLoader(),
                "dev.essence.discord.commands.Command", "essence.", getCommandModule(command.getName()));
    }

    /**
     * The /link and /unlink commands belong to the account-linking service, everything else to the Discord service.
     */
    private IEssenceModule getCommandModule(final String commandName) {
        if ((commandName.equalsIgnoreCase("link") || commandName.equalsIgnoreCase("unlink")) && discordLink != null && discordLink.isEnabled()) {
            return discordLink.getLinkManager();
        }
        return jda;
    }

    public DiscordLink getDiscordLink() {
        return discordLink;
    }
}
