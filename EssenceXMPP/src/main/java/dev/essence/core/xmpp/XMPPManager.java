package dev.essence.core.xmpp;

import dev.essence.core.Console;
import dev.essence.core.IConf;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.IUser;
import org.bukkit.entity.Player;
import org.jivesoftware.smack.Chat;
import org.jivesoftware.smack.ChatManager;
import org.jivesoftware.smack.ChatManagerListener;
import org.jivesoftware.smack.ConnectionConfiguration;
import org.jivesoftware.smack.MessageListener;
import org.jivesoftware.smack.Roster.SubscriptionMode;
import org.jivesoftware.smack.XMPPConnection;
import org.jivesoftware.smack.XMPPException;
import org.jivesoftware.smack.packet.Message;
import org.jivesoftware.smack.packet.Presence;
import org.jivesoftware.smack.util.StringUtils;

import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

import static dev.essence.core.I18n.tlLiteral;

public class XMPPManager extends Handler implements MessageListener, ChatManagerListener, IConf {
    private static final Logger logger = EssenceXMPP.getWrappedLogger();
    private static final SimpleFormatter formatter = new SimpleFormatter();
    private static final int DEFAULT_PORT = 5222;
    private final transient EssenceConfiguration config;
    private final transient Map<String, Chat> chats = Collections.synchronizedMap(new HashMap<>());
    private final transient Set<LogRecord> logrecords = Collections.synchronizedSet(new HashSet<>());
    private final transient IEssenceXMPP parent;
    private transient XMPPConnection connection;
    private transient ChatManager chatManager;
    private transient List<String> logUsers;
    private transient Level logLevel;
    private transient boolean ignoreLagMessages = true;
    private transient Thread loggerThread;

    XMPPManager(final IEssenceXMPP parent) {
        super();
        this.parent = parent;
        config = new EssenceConfiguration(new File(parent.getDataFolder(), "config.yml"), "/config.yml", EssenceXMPP.class);
        reloadConfig();
    }

    boolean sendMessage(final String address, final String message) {
        if (address != null && !address.isEmpty()) {
            try {
                startChat(address);
                final Chat chat;
                synchronized (chats) {
                    chat = chats.get(address);
                }
                if (chat != null) {
                    if (!connection.isConnected()) {
                        disconnect();
                        connect();
                    }
                    chat.sendMessage(FormatUtil.stripFormat(message));
                    dev.essence.core.metrics.MetricsAccess.increment(parent.getEss(), dev.essence.core.metrics.MetricsCatalog.KEY_MC_TO_XMPP);
                    return true;
                }
            } catch (final XMPPException ex) {
                disableChat(address);
            }
        }
        return false;
    }

    @Override
    public void processMessage(final Chat chat, final Message msg) {
        // Normally we should log the error message
        // But we would create a loop if the connection to a log-user fails.
        if (msg.getType() != Message.Type.error && msg.getBody().length() > 0) {
            final String message = msg.getBody();
            // The address is resolved once here and every branch that needs a player uses it, so no branch can be
            // left building a prefix or a broadcast out of a link that does not exist.
            final String address = StringUtils.parseBareAddress(chat.getParticipant());
            final IUser sender = parent.getUserByAddress(address);
            switch (message.charAt(0)) {
                case '@':
                    if (sender == null) {
                        answerUnlinked(chat, address);
                        return;
                    }
                    sendPrivateMessage(chat, sender, message);
                    break;
                case '/':
                    // Commands answer to the op-users list, not to a linked account, so this branch keeps working
                    // for an address that has not run /setxmpp.
                    sendCommand(chat, message);
                    break;
                default:
                    if (sender == null) {
                        answerUnlinked(chat, address);
                        return;
                    }
                    parent.broadcastMessage(sender, "=" + sender.getBase().getDisplayName() + ": " + message, address);
                    break;
            }
            dev.essence.core.metrics.MetricsAccess.increment(parent.getEss(), dev.essence.core.metrics.MetricsCatalog.KEY_XMPP_TO_MC);
        }
    }

    /**
     * The port the connection uses, read from {@code xmpp.port}.
     *
     * <p>A value that is not a port used to be replaced with 5222 without a word, so the connection went somewhere the
     * operator never asked for and the only line logged was the attempt itself. The rejection now names the key, the
     * value and the port in use instead, and an absent key stays quiet because 5222 is the documented default.</p>
     *
     * @return the port the connection uses
     */
    int configuredPort() {
        final String configured = config.getString("xmpp.port", null);
        if (configured == null || configured.trim().isEmpty()) {
            return DEFAULT_PORT;
        }
        final Integer port = parsedPort(configured.trim());
        if (port != null) {
            return port;
        }
        logger.warning("config.yml: xmpp.port '" + configured + "' is not a port (a number from 1 to 65535), so the"
                + " connection uses " + DEFAULT_PORT + " instead");
        return DEFAULT_PORT;
    }

    /** The port that text names, or null when it names none: digits only, inside the range a port has. */
    private static Integer parsedPort(final String text) {
        try {
            final int port = Integer.parseInt(text);
            return port > 0 && port <= 65535 ? port : null;
        } catch (final NumberFormatException notANumber) {
            return null;
        }
    }

    private boolean connect() {
        final String server = config.getString("xmpp.server", null);
        if (server == null || server.equals("example.com")) {
            logger.log(Level.WARNING, tlLiteral("xmppNotConfigured"));
            return false;
        }
        final int port = configuredPort();
        final String serviceName = config.getString("xmpp.servicename", server);
        final String xmppuser = config.getString("xmpp.user", null);
        final String password = config.getString("xmpp.password", null);
        final boolean requireTLS = config.getBoolean("xmpp.require-server-tls", false);
        final ConnectionConfiguration connConf = new ConnectionConfiguration(server, port, serviceName);
        final String stringBuilder = "Connecting to xmpp server " + server + ":" + port + " as user " + xmppuser + ".";
        logger.log(Level.INFO, stringBuilder);
        connConf.setSASLAuthenticationEnabled(config.getBoolean("xmpp.sasl-enabled", false));
        connConf.setSendPresence(true);
        connConf.setReconnectionAllowed(true);
        connConf.setDebuggerEnabled(config.getBoolean("debug", false));
        if (requireTLS) {
            // "enabled" (TLS optional) is the default
            connConf.setSecurityMode(ConnectionConfiguration.SecurityMode.required);
        }
        connection = new XMPPConnection(connConf);
        try {
            connection.connect();

            connection.login(xmppuser, password, "Essence-XMPP");
            connection.sendPacket(new Presence(Presence.Type.available, "No one online.", 2, Presence.Mode.available));

            connection.getRoster().setSubscriptionMode(SubscriptionMode.accept_all);
            chatManager = connection.getChatManager();
            chatManager.addChatListener(this);
            return true;
        } catch (final XMPPException ex) {
            logger.log(Level.WARNING, "Failed to connect to server: " + server, ex);
            logger.log(Level.WARNING, "Connected: " + connection.isConnected());
            logger.log(Level.WARNING, "Secure: " + connection.isSecureConnection());
            logger.log(Level.WARNING, "Using TLS: " + connection.isUsingTLS());
            logger.log(Level.WARNING, "Authenticated: " + connection.getSASLAuthentication().isAuthenticated());
            return false;
        }
    }

    final void disconnect() {
        // The thread is told it is no longer the relay before it is interrupted: a restart that only interrupts would
        // leave the old thread to wake up as the relay again, and two threads sending every line is worse than none.
        final Thread relay = loggerThread;
        loggerThread = null;
        if (relay != null) {
            relay.interrupt();
        }
        if (chatManager != null) {
            chatManager.removeChatListener(this);
            chatManager = null;
        }
        if (connection != null) {
            connection.disconnect(new Presence(Presence.Type.unavailable));
        }
    }

    final void updatePresence() {
        if (connection == null) {
            parent.getEss().getLogger().warning(parent.getEss().getAdventureFacet().miniToLegacy(tlLiteral("xmppNotConfigured")));
            return;
        }

        final int usercount;
        final StringBuilder stringBuilder = new StringBuilder();

        usercount = parent.getEss().getOnlinePlayers().size();

        if (usercount == 0) {
            final String presenceMsg = "No one online.";
            connection.sendPacket(new Presence(Presence.Type.available, presenceMsg, 2, Presence.Mode.dnd));
        }
        if (usercount == 1) {
            final String presenceMsg = "1 player online.";
            connection.sendPacket(new Presence(Presence.Type.available, presenceMsg, 2, Presence.Mode.available));
        }
        if (usercount > 1) {
            stringBuilder.append(usercount).append(" players online.");
            connection.sendPacket(new Presence(Presence.Type.available, stringBuilder.toString(), 2, Presence.Mode.available));
        }
    }

    @Override
    public void chatCreated(final Chat chat, final boolean createdLocally) {
        if (!createdLocally) {
            chat.addMessageListener(this);
            final Chat old = chats.put(StringUtils.parseBareAddress(chat.getParticipant()), chat);
            if (old != null) {
                old.removeMessageListener(this);
            }
        }
    }

    @Override
    public final void reloadConfig() {
        logger.removeHandler(this);
        config.load();
        synchronized (chats) {
            disconnect();
            chats.clear();
            if (!connect()) {
                return;
            }
        }
        if (config.getBoolean("log-enabled", false)) {
            logger.addHandler(this);
            logUsers = config.getList("log-users", String.class);
            logLevel = configuredLogLevel();
            ignoreLagMessages = config.getBoolean("ignore-lag-messages", true);
            // Started here, after the list and the level it reads: started before them, a record that arrived in
            // between met a null logUsers and took the thread down with a NullPointerException nothing reported.
            startLoggerThread();
        }
    }

    /**
     * The level the relay filters on, read from {@code log-level}.
     *
     * <p>A word that is not a level name (an operator writing {@code warn} for {@code warning}, say) used to be
     * replaced with {@code INFO} without a word, so the file looked applied while every INFO line the server produced
     * went out over XMPP. The rejection now names the key, the word and the level in use instead, and a word the
     * shipped file documents stays quiet.</p>
     *
     * @return the level the relay filters on
     */
    Level configuredLogLevel() {
        final String configured = config.getString("log-level", "info");
        try {
            return Level.parse(configured.toUpperCase(Locale.ENGLISH));
        } catch (final IllegalArgumentException notALevel) {
            logger.warning("config.yml: log-level '" + configured + "' is not a level name (expected 'info',"
                    + " 'warning' or 'severe'), so the XMPP relay is using INFO instead");
            return Level.INFO;
        }
    }

    @Override
    public void publish(final LogRecord logRecord) {
        try {
            if (ignoreLagMessages && logRecord.getMessage().equals("Can't keep up! Did the system time change, or is the server overloaded?")) {
                return;
            }
            if (logRecord.getLevel().intValue() >= logLevel.intValue()) {
                synchronized (logrecords) {
                    logrecords.add(logRecord);
                }
            }
        } catch (final Exception ignored) {
            // Ignore all exceptions
            // Otherwise we create a loop.
        }
    }

    @Override
    public void flush() {
        // Ignore this
    }

    @Override
    public void close() throws SecurityException {
        // Ignore this
    }

    private void startLoggerThread() {
        final Thread thread = new Thread(() -> {
            final Set<LogRecord> copy = new HashSet<>();
            final Set<String> failedUsers = new HashSet<>();
            boolean running = true;
            // "am I still the relay" is asked of the manager on every pass rather than kept in a flag this thread
            // shares with its successor: the flag was cleared by a disconnect and never set again, so the thread a
            // reload started exited on its first test and the server relayed nothing until it was restarted.
            while (running && loggerThread == Thread.currentThread()) {
                synchronized (logrecords) {
                    if (!logrecords.isEmpty()) {
                        copy.addAll(logrecords);
                        logrecords.clear();
                    }
                }
                if (!copy.isEmpty()) {
                    for (final String user : logUsers) {
                        try {
                            XMPPManager.this.startChat(user);
                            for (final LogRecord logRecord : copy) {
                                final String message = formatter.format(logRecord);
                                if (!XMPPManager.this.sendMessage(user, FormatUtil.stripLogColorFormat(message))) {
                                    failedUsers.add(user);
                                    break;
                                }

                            }
                        } catch (final XMPPException ex) {
                            failedUsers.add(user);
                            logger.removeHandler(XMPPManager.this);
                            logger.log(Level.SEVERE, "Failed to deliver log message! Disabling logging to XMPP.", ex);
                        }
                    }
                    dropUndeliveredLogUsers(failedUsers);
                    failedUsers.clear();
                    if (logUsers.isEmpty()) {
                        logger.removeHandler(XMPPManager.this);
                        running = false;
                    }
                    copy.clear();
                }
                try {
                    Thread.sleep(2000);
                } catch (final InterruptedException ex) {
                    running = false;
                }
            }
            // Only the thread the manager still holds removes the handler: a restart has already re-added it, and the
            // thread being replaced must not take it away from its successor a second later.
            if (loggerThread == Thread.currentThread()) {
                logger.removeHandler(XMPPManager.this);
            }
        });
        loggerThread = thread;
        thread.start();
    }

    private void startChat(final String address) throws XMPPException {
        if (chatManager == null) {
            return;
        }
        synchronized (chats) {
            if (!chats.containsKey(address)) {
                final Chat chat = chatManager.createChat(address, this);
                if (chat == null) {
                    throw new XMPPException("Could not start Chat with " + address);
                }
                chats.put(address, chat);
            }
        }
    }

    /**
     * Answers an XMPP user whose address no player has linked, with the command that links it.
     *
     * @param chat the chat the line arrived on
     * @param address the bare address that is not linked
     */
    private void answerUnlinked(final Chat chat, final String address) {
        try {
            chat.sendMessage("That address is not linked to a Minecraft account. Run /setxmpp " + address + " in game to link it.");
        } catch (final XMPPException ex) {
            logger.log(Level.WARNING, "Failed to answer the unlinked XMPP address " + address + ".", ex);
        }
    }

    private void sendPrivateMessage(final Chat chat, final IUser sender, final String message) {
        final String[] parts = message.split(" ", 2);
        if (parts.length == 2) {
            final List<Player> matches = parent.getServer().matchPlayer(parts[0].substring(1));

            if (matches.isEmpty()) {
                try {
                    chat.sendMessage("User " + parts[0] + " not found");
                } catch (final XMPPException ex) {
                    logger.log(Level.WARNING, "Failed to send xmpp message.", ex);
                }
            } else {
                final String from = "[" + sender.getBase().getDisplayName() + ">";
                for (final Player p : matches) {
                    p.sendMessage(from + p.getDisplayName() + "]  " + message);
                }
            }
        }
    }

    private void sendCommand(final Chat chat, final String message) {
        if (config.getList("op-users", String.class).contains(StringUtils.parseBareAddress(chat.getParticipant()))) {
            parent.getServer().getScheduler().runTask(parent, () -> {
                try {
                    parent.getServer().dispatchCommand(Console.getInstance().getCommandSender(), message.substring(1));
                } catch (final Exception ex) {
                    logger.log(Level.SEVERE, ex.getMessage(), ex);
                }
            });
        }
    }

    /**
     * Drops the log users whose line could not be delivered, and names them.
     *
     * <p>The relay loop removed them from {@code logUsers} without a word, while its sibling branch (an
     * {@code XMPPException} from {@code startChat}) logged "Failed to deliver log message! Disabling logging to XMPP."
     * One cause spoke and the other, the commoner one, did not, so an operator's log mirror stopped after a single
     * failed line and nothing said it had. The address named here is the one the operator wrote in {@code log-users},
     * not a resolved JID, and no credential is involved.</p>
     *
     * @param failed the addresses whose line could not be delivered; the caller clears the set afterwards so one
     *               address is named once rather than every two seconds
     */
    void dropUndeliveredLogUsers(final Set<String> failed) {
        if (failed.isEmpty()) {
            return;
        }
        logUsers.removeAll(failed);
        logger.warning("Stopped relaying the server log to " + String.join(", ", failed)
                + ": a line could not be delivered to that address, so /xmpp reload is needed to add it back");
    }

    private void disableChat(final String address) {
        final Chat chat = chats.get(address);
        if (chat != null) {
            chat.removeMessageListener(this);
            chats.remove(address);
        }
    }

    public boolean isConfigValid() {
        final String server = config.getString("xmpp.server", null);
        return server != null && !server.equals("example.com");
    }
}
