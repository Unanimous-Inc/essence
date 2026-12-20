package dev.essence.discordlink;

import com.google.common.collect.ImmutableSet;
import dev.essence.api.v2.services.discord.DiscordService;
import dev.essence.api.v2.services.discord.InteractionException;
import dev.essence.api.v2.services.discordlink.DiscordLinkService;
import dev.essence.core.IEssence;
import dev.essence.discord.EssenceDiscord;
import dev.essence.discordlink.commands.discord.AccountInteractionCommand;
import dev.essence.discordlink.commands.discord.LinkInteractionCommand;
import dev.essence.discordlink.commands.discord.UnlinkInteractionCommand;
import dev.essence.discordlink.listeners.LinkBukkitListener;
import dev.essence.discordlink.rolesync.RoleSyncManager;
import org.bukkit.Server;
import org.bukkit.plugin.ServicePriority;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Discord account linking, formerly the EssenceDiscordLink plugin.
 */
public class DiscordLink {
    private final EssenceDiscord plugin;
    private final IEssence ess;

    private final DiscordService api;
    private DiscordLinkSettings settings;
    private AccountStorage accounts;
    private AccountLinkManager linkManager;
    private RoleSyncManager roleSyncManager;

    public DiscordLink(final EssenceDiscord plugin, final IEssence ess) {
        this.plugin = plugin;
        this.ess = ess;

        this.migrateLegacyData();

        this.api = plugin.getServer().getServicesManager().load(DiscordService.class);
        if (this.api == null) {
            plugin.getLogger().log(Level.SEVERE, "Discord account linking is disabled: the Discord service is not available.");
            return;
        }

        this.settings = new DiscordLinkSettings(this);
        ess.addReloadListener(this.settings);
        try {
            this.accounts = new AccountStorage(this);
        } catch (final IOException e) {
            plugin.getLogger().log(Level.SEVERE, "Unable to create link accounts file", e);
            return;
        }

        this.roleSyncManager = new RoleSyncManager(this);
        this.roleSyncManager.start();
        this.linkManager = new AccountLinkManager(this, this.accounts, this.roleSyncManager);

        plugin.getServer().getPluginManager().registerEvents(new LinkBukkitListener(this), plugin);
        plugin.getServer().getServicesManager().register(DiscordLinkService.class, this.linkManager, plugin, ServicePriority.Normal);

        if (!(this.api.getInteractionController().getCommand("link") instanceof LinkInteractionCommand)) {
            try {
                this.api.getInteractionController().registerCommand(new AccountInteractionCommand(this.linkManager));
                this.api.getInteractionController().registerCommand(new LinkInteractionCommand(this.linkManager));
                this.api.getInteractionController().registerCommand(new UnlinkInteractionCommand(this.linkManager));
            } catch (final InteractionException e) {
                plugin.getLogger().log(Level.SEVERE, "Unable to register the Discord link commands", e);
                return;
            }
        }

        ess.getPermissionsHandler().registerContext("essence:linked", user ->
                Collections.singleton(String.valueOf(this.linkManager.isLinked(user.getUUID()))), () -> ImmutableSet.of("true", "false"));
    }

    private void migrateLegacyData() {
        final File oldFolder = new File(this.plugin.getDataFolder().getParentFile(), "EssenceDiscordLink");
        if (!oldFolder.isDirectory()) {
            return;
        }

        this.copyIfMissing(new File(oldFolder, "config.yml"), new File(this.plugin.getDataFolder(), "discordlink.yml"));
        this.copyIfMissing(new File(oldFolder, "accounts.json"), new File(this.plugin.getDataFolder(), "accounts.json"));
    }

    private void copyIfMissing(final File from, final File to) {
        if (to.exists() || !from.isFile()) {
            return;
        }
        try {
            Files.copy(from.toPath(), to.toPath(), StandardCopyOption.COPY_ATTRIBUTES);
        } catch (final IOException ex) {
            this.plugin.getLogger().log(Level.WARNING, "Could not migrate " + from.getName() + ".", ex);
        }
    }

    public void shutdown() {
        if (this.roleSyncManager != null) {
            this.roleSyncManager.shutdown();
        }
        if (this.accounts != null) {
            this.accounts.shutdown();
        }
    }

    public void onReload() {
        if (this.roleSyncManager != null) {
            this.roleSyncManager.onReload();
        }
    }

    public boolean isEnabled() {
        return this.linkManager != null;
    }

    public EssenceDiscord getPlugin() {
        return this.plugin;
    }

    public File getDataFolder() {
        return this.plugin.getDataFolder();
    }

    public Server getServer() {
        return this.plugin.getServer();
    }

    public Logger getLogger() {
        return this.plugin.getLogger();
    }

    public IEssence getEss() {
        return this.ess;
    }

    public DiscordService getApi() {
        return this.api;
    }

    public DiscordLinkSettings getSettings() {
        return this.settings;
    }

    public AccountStorage getAccountStorage() {
        return this.accounts;
    }

    public AccountLinkManager getLinkManager() {
        return this.linkManager;
    }
}
