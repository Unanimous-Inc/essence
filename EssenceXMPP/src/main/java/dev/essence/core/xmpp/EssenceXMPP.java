package dev.essence.core.xmpp;

import dev.essence.core.EssenceLogger;
import dev.essence.core.IEssence;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.legacy.api.IUser;
import org.bstats.charts.SimplePie;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

import static dev.essence.core.I18n.tlLiteral;

public class EssenceXMPP extends JavaPlugin implements IEssenceXMPP {
    /**
     * bStats id for this addon.
     *
     * <p>TODO: a maintainer must supply a dedicated id. Zero means "do not report",
     * so the addon never sends data under the upstream EssentialsX ids.</p>
     */
    private static final int BSTATS_PLUGIN_ID = 0;
    private static EssenceXMPP instance = null;
    private transient UserManager users;
    private transient XMPPManager xmpp;
    private transient IEssence ess;
    private transient MetricsWrapper metrics = null;

    static IEssenceXMPP getInstance() {
        return instance;
    }

    static void updatePresence() {
        instance.xmpp.updatePresence();
    }

    @Override
    public void onEnable() {
        EssenceLogger.updatePluginLogger(this);
        instance = this;

        final PluginManager pluginManager = getServer().getPluginManager();
        ess = (IEssence) pluginManager.getPlugin("Essence");
        if (!this.getDescription().getVersion().equals(ess.getDescription().getVersion())) {
            getLogger().log(Level.WARNING, ess.getAdventureFacet().miniToLegacy(tlLiteral("versionMismatchAll")));
        }
        if (!ess.isEnabled()) {
            this.setEnabled(false);
            return;
        }

        final EssenceXMPPPlayerListener playerListener = new EssenceXMPPPlayerListener(ess);
        pluginManager.registerEvents(playerListener, this);

        users = new UserManager(this.getDataFolder());
        xmpp = new XMPPManager(this);

        ess.addReloadListener(users);
        ess.addReloadListener(xmpp);

        if (metrics == null) {
            metrics = new MetricsWrapper(this, BSTATS_PLUGIN_ID, true);
            metrics.addCustomChart(new SimplePie("config-valid", () -> xmpp.isConfigValid() ? "yes" : "no"));
        }
    }

    public static Logger getWrappedLogger() {
        try {
            return EssenceLogger.getLoggerProvider("EssenceXMPP");
        } catch (Throwable ignored) {
            // In case Essence isn't installed/loaded
            return Logger.getLogger("EssenceXMPP");
        }
    }

    @Override
    public void onDisable() {
        if (metrics != null) {
            metrics.shutdown();
        }
        if (xmpp != null) {
            xmpp.disconnect();
        }
        instance = null;
    }

    @Override
    public boolean onCommand(final CommandSender sender, final Command command, final String commandLabel, final String[] args) {
        metrics.markCommand(command.getName(), true);
        return ess.onCommandEssence(sender, command, commandLabel, args, EssenceXMPP.class.getClassLoader(), "dev.essence.core.xmpp.Command", "essence.", null);
    }

    @Override
    public void setAddress(final Player user, final String address) {
        linkAddress(user, address);
    }

    @Override
    public boolean linkAddress(final Player user, final String address) {
        final String username = user.getName().toLowerCase(Locale.ENGLISH);
        return instance.users.linkAddress(username, address);
    }

    @Override
    public String getAddress(final String name) {
        return instance.users.getAddress(name);
    }

    @Override
    public IUser getUserByAddress(final String address) {
        final String username = instance.users.getUserByAddress(address);
        return username == null ? null : ess.getUser(username);
    }

    @Override
    public boolean toggleSpy(final Player user) {
        final String username = user.getName().toLowerCase(Locale.ENGLISH);
        final boolean wasSpy = instance.users.isSpy(username);
        // The answer is the state the store holds, not the one asked for: a refused write leaves the file's own value.
        return instance.users.writeSpy(username, !wasSpy) ? !wasSpy : wasSpy;
    }

    @Override
    public Boolean toggleSpyAndConfirm(final Player user) {
        final String username = user.getName().toLowerCase(Locale.ENGLISH);
        final boolean spy = !instance.users.isSpy(username);
        return instance.users.writeSpy(username, spy) ? Boolean.valueOf(spy) : null;
    }

    @Override
    public String getAddress(final Player user) {
        return instance.users.getAddress(user.getName());
    }

    @Override
    public boolean sendMessage(final Player user, final String message) {
        return instance.xmpp.sendMessage(instance.users.getAddress(user.getName()), message);
    }

    @Override
    public boolean sendMessage(final String address, final String message) {
        return instance.xmpp.sendMessage(address, message);
    }

    @Override
    public List<String> getSpyUsers() {
        return instance.users.getSpyUsers();
    }

    @Override
    public void broadcastMessage(final IUser sender, final String message, final String xmppAddress) {
        ess.broadcastMessage(sender, message);
        // A spy copy has nobody to answer: the operator who ran /xmppspy is not part of this conversation, so the log is
        // the only place a copy that never left can be seen. The addresses are collected and warned about once, after
        // the loop, so a server whose XMPP link is down gets one line per chat message rather than one per spy.
        final List<String> unreached = new ArrayList<>();
        try {
            for (final String address : getSpyUsers()) {
                if (!address.equalsIgnoreCase(xmppAddress) && !sendMessage(address, message)) {
                    unreached.add(address);
                }
            }
        } catch (final Exception ignored) {
            // The catch that was always here: an address that throws still ends the loop, and whatever did not reach
            // its spy before the throw is reported below like any other dropped copy.
        }
        reportUnreachedCopies(sender.getName() + "'s message", unreached);
    }

    /**
     * Reports the spy copies of one event that did not go out, as a single line naming each address.
     *
     * <p>The spy operator has no reply to read, so the log is the only place a dropped copy can appear, and both the
     * player-message path and the join/quit/chat listener report through this one sentence rather than one of them
     * staying silent.</p>
     *
     * @param copy what was being copied, as the line should name it
     * @param unreached the addresses that did not receive it
     */
    static void reportUnreachedCopies(final String copy, final List<String> unreached) {
        if (unreached.isEmpty()) {
            return;
        }
        EssenceXMPP.getWrappedLogger().log(Level.WARNING, "The XMPP spy copy of " + copy + " did not reach "
                + unreached.size() + " spy address(es): " + String.join(", ", unreached)
                + ". Check the XMPP connection.");
    }

    @Override
    public IEssence getEss() {
        return ess;
    }
}
