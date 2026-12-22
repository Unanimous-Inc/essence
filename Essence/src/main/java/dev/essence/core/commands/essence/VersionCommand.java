package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.adventure.ComponentHolder;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.core.economy.EconomyLayer;
import dev.essence.core.economy.EconomyLayers;
import dev.essence.core.utils.PrimaryThread;
import dev.essence.core.utils.VersionUtil;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class VersionCommand extends EssenceTreeNode {

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.version");
    }

    private static final List<String> versionPlugins = Arrays.asList(
            "Vault", // API
            "Reserve", // API
            "PlaceholderAPI", // API
            "CMI", // potential for issues
            "Towny", // past issues; admins should ensure latest
            "ChestShop", // past issues; admins should ensure latest
            "Citizens", // fires player events
            "LuckPerms", // permissions (recommended)
            "UltraPermissions",
            "PermissionsEx", // permissions (unsupported)
            "GroupManager", // permissions (unsupported)
            "bPermissions", // permissions (unsupported)
            "DiscordSRV", // potential for issues if EssenceDiscord is installed

            // Chat signing bypass plugins that can potentially break EssenceChat
            "AntiPopup",
            "NoChatReports",
            "NoEncryption"
    );

    public VersionCommand() {
        super("version", "ver");
    }

    @Override
    protected void run(CommandSource sender, String commandLabel, String[] args) throws Exception {
        if (sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.version")) {
            // Returning here answered nothing at all, so a refused player could not tell a permission problem from a
            // broken command; every sibling node in this tree names the node it refused on.
            throw new TranslatableException("noPerm", "essence.version");
        }

        boolean isMismatched = false;
        boolean isVaultInstalled = false;
        boolean isUnsupported = false;
        final VersionUtil.SupportStatus supportStatus = VersionUtil.getServerSupportStatus();
        final PluginManager pm = Bukkit.getPluginManager();
        final String essVer = pm.getPlugin("Essence").getDescription().getVersion();

        final String serverMessageKey;
        if (supportStatus.isSupported()) {
            serverMessageKey = "versionOutputFine";
        } else if (supportStatus == VersionUtil.SupportStatus.UNSTABLE) {
            serverMessageKey = "versionOutputUnsupported";
        } else {
            serverMessageKey = "versionOutputWarn";
        }

        sender.sendTl(serverMessageKey, "Server", Bukkit.getBukkitVersion() + " " + Bukkit.getVersion());
        sender.sendTl(serverMessageKey, "Brand", Bukkit.getName());
        sender.sendTl("versionOutputFine", "Essence", essVer);

        for (final Plugin plugin : pm.getPlugins()) {
            final PluginDescriptionFile desc = plugin.getDescription();
            String name = desc.getName();
            final String version = desc.getVersion();

            if (name.startsWith("Essence") && !name.equalsIgnoreCase("Essence")) {
                if (VersionUtil.officialPlugins.contains(name)) {
                    name = name.replace("Essence", "Essence");

                    if (!version.equalsIgnoreCase(essVer)) {
                        isMismatched = true;
                        sender.sendTl("versionOutputWarn", name, version);
                    } else {
                        sender.sendTl("versionOutputFine", name, version);
                    }
                } else {
                    sender.sendTl("versionOutputUnsupported", name, version);
                    isUnsupported = true;
                }
            }

            if (versionPlugins.contains(name)) {
                if (VersionUtil.warnPlugins.contains(name)) {
                    sender.sendTl("versionOutputUnsupported", name, version);
                    isUnsupported = true;
                } else {
                    sender.sendTl("versionOutputFine", name, version);
                }
            }

            if (name.equals("Vault")) isVaultInstalled = true;
        }

        final String layer;
        if (ess.getSettings().isEcoDisabled()) {
            layer = "Disabled";
        } else if (EconomyLayers.isLayerSelected()) {
            final EconomyLayer economyLayer = EconomyLayers.getSelectedLayer();
            layer = economyLayer.getName() + " (" + economyLayer.getBackendName() + ")";
        } else {
            layer = "None";
        }
        sender.sendTl("versionOutputEconLayer", layer);

        if (isMismatched) {
            sender.sendTl("versionMismatchAll");
        }

        if (!isVaultInstalled) {
            sender.sendTl("versionOutputVaultMissing");
        }

        if (isUnsupported) {
            sender.sendTl("versionOutputUnsupportedPlugins");
        }

        switch (supportStatus) {
            case NMS_CLEANROOM:
                sender.sendTl("serverUnsupportedCleanroom");
                break;
            case DANGEROUS_FORK:
                sender.sendTl("serverUnsupportedDangerous");
                break;
            case STUPID_PLUGIN:
                sender.sendTl("serverUnsupportedDumbPlugins");
                break;
            case UNSTABLE:
                sender.sendTl("serverUnsupportedMods");
                break;
            case OUTDATED:
                sender.sendTl("serverUnsupported");
                break;
            case LIMITED:
                sender.sendTl("serverUnsupportedLimitedApi");
                break;
        }
        if (VersionUtil.getSupportStatusClass() != null) {
            sender.sendTl("serverUnsupportedClass", VersionUtil.getSupportStatusClass());
        }

        sender.sendTl("versionFetching");
        ess.runTaskAsynchronously(() -> {
            // The fetch is what needs this thread; every line it produces is written to the sender's connection, which
            // belongs to the primary one.
            final ComponentHolder[] messages = ess.getUpdateChecker().getVersionMessages(true, true, sender);
            PrimaryThread.run(ess, () -> {
                for (final ComponentHolder component : messages) {
                    sender.sendComponent(component);
                }
            });
        });
    }
}
