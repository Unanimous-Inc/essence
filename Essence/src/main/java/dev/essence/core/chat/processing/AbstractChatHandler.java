package dev.essence.core.chat.processing;

import dev.essence.core.ChargeException;
import dev.essence.core.Essence;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.core.Trade;
import dev.essence.core.User;
import dev.essence.core.utils.FormatUtil;
import dev.essence.legacy.api.events.LocalChatSpyEvent;
import dev.essence.legacy.provider.AbstractChatEvent;
import dev.essence.api.v2.ChatType;
import dev.essence.api.v2.events.chat.ChatEvent;
import dev.essence.api.v2.events.chat.GlobalChatEvent;
import dev.essence.api.v2.events.chat.LocalChatEvent;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.scoreboard.Team;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import static dev.essence.core.I18n.tlLiteral;

public abstract class AbstractChatHandler {

    protected final Essence ess;
    protected final Server server;
    protected final ChatProcessingCache cache;

    protected AbstractChatHandler(Essence ess) {
        this.ess = ess;
        this.server = ess.getServer();
        this.cache = new ChatProcessingCache();
    }

    /**
     * Apply chat formatting from config and from translations according to chat type.
     * <p>
     * Handled at {@link org.bukkit.event.EventPriority#LOWEST} on both preview and chat events.
     */
    protected void handleChatFormat(AbstractChatEvent event) {
        if (isAborted(event)) {
            return;
        }

        final User user = ess.getUser(event.getPlayer());

        if (user == null) {
            event.setCancelled(true);
            return;
        }

        // Ensure we're getting the latest display name
        user.setDisplayNick();

        // Reuse cached IntermediateChat if available
        ChatProcessingCache.ProcessedChat chat = cache.getProcessedChat(event.getPlayer());
        if (chat == null) {
            chat = new ChatProcessingCache.ProcessedChat(user, getChatType(user, event.getMessage()), event.getMessage());
            cache.setProcessedChat(event.getPlayer(), chat);
        }

        final long configRadius = ess.getSettings().getChatRadius();
        chat.setRadius(Math.max(configRadius, 0));

        final String formatted = FormatUtil.formatMessage(user, "essence.chat", event.getMessage());
        // This listener should apply the general chat formatting only...then return control back the event handler
        event.setMessage(formatted);

        if (ChatColor.stripColor(event.getMessage()).isEmpty()) {
            // The sender's own codes left nothing to send, and cancelling in silence reads the same as the server
            // dropping the line: say which of the two happened.
            user.sendTl("chatEmptyMessage");
            event.setCancelled(true);
            return;
        }

        final String group = user.getGroup();
        final String world = user.getWorld().getName();
        final String username = user.getName();
        final String nickname = user.getFormattedNickname();

        final Player player = user.getBase();
        final String prefix = FormatUtil.replaceFormat(ess.getPermissionsHandler().getPrefix(player));
        final String suffix = FormatUtil.replaceFormat(ess.getPermissionsHandler().getSuffix(player));
        final Team team = player.getScoreboard().getPlayerTeam(player);

        final ChatType chatType = chat.getType();
        String format = ess.getSettings().getChatFormat(group, chat.getRadius() > 0 && chatType == ChatType.UNKNOWN ? ChatType.LOCAL : chatType);
        format = format.replace("{0}", group.replace("%", "%%"));
        format = format.replace("{10}", world.replace("%", "%%"));
        format = format.replace("{1}", ess.getSettings().getWorldAlias(world).replace("%", "%%"));
        format = format.replace("{2}", world.substring(0, 1).toUpperCase(Locale.ENGLISH).replace("%", "%%"));
        format = format.replace("{3}", team == null ? "" : team.getPrefix().replace("%", "%%"));
        format = format.replace("{4}", team == null ? "" : team.getSuffix().replace("%", "%%"));
        format = format.replace("{5}", team == null ? "" : team.getDisplayName().replace("%", "%%"));
        format = format.replace("{6}", prefix.replace("%", "%%"));
        format = format.replace("{7}", suffix.replace("%", "%%"));
        format = format.replace("{8}", username.replace("%", "%%"));
        format = format.replace("{9}", (nickname == null ? username : nickname).replace("%", "%%"));

        // Local, shout and question chat types are only enabled when there's a valid radius
        if (chat.getRadius() > 0 && !event.getMessage().isEmpty()) {
            if (event.getMessage().length() > 1 && ((chat.getType() == ChatType.SHOUT && event.getMessage().charAt(0) == ess.getSettings().getChatShout()) || (chat.getType() == ChatType.QUESTION && event.getMessage().charAt(0) == ess.getSettings().getChatQuestion()))) {
                event.setMessage(event.getMessage().substring(1).trim());
            }

            // Prevent messages like "!&c" or "?&c" from being sent which would cause an empty message
            if (ChatColor.stripColor(event.getMessage()).isEmpty()) {
                user.sendTl("chatEmptyMessage");
                event.setCancelled(true);
                return;
            }

            if (chat.getType() == ChatType.UNKNOWN) {
                format = ess.getAdventureFacet().miniToLegacy(tlLiteral("chatTypeLocal")).concat(format);
            } else {
                format = ess.getAdventureFacet().miniToLegacy(tlLiteral(chat.getType().key() + "Format", format));
            }
        }

        // Long live pointless synchronized blocks!
        synchronized (format) {
            event.setFormat(format);
        }
    }

    /**
     * Handle the recipient filtering and permissions checks for local chat, if enabled.
     * <p>
     * Runs at {@link org.bukkit.event.EventPriority#NORMAL} priority on submitted chat events only.
     */
    protected void handleChatRecipients(AbstractChatEvent event) {
        if (isAborted(event)) {
            return;
        }

        final ChatProcessingCache.Chat chat = cache.getProcessedChat(event.getPlayer());
        final User user = chat.getUser();

        // The node that buys a chat type is read whatever the radius is: a shout or a question is typed from the
        // prefix before the radius is known, so gating it below the radius branch would hand the type to everyone
        // on the servers that never set chat.radius.
        if (!event.getMessage().isEmpty() && chat.getType() != ChatType.UNKNOWN) {
            if (!user.isAuthorized("essence.chat." + chat.getType().key())) {
                final String chatType = chat.getType().name();
                user.sendTl("notAllowedTo" + chatType.charAt(0) + chatType.substring(1).toLowerCase(Locale.ENGLISH));
                event.setCancelled(true);
                return;
            }

            // The node that keeps a shout or a question off a player's screen is read here, beside the node that
            // sends it, so a server that never set chat.radius still honours it on the global path.
            event.removeRecipients(player -> !ess.getUser(player).isAuthorized("essence.chat.receive." + chat.getType().key()));
        }

        // If local chat is enabled, handle the recipients here; else we can just fire the chat event and return
        if (chat.getRadius() < 1) {
            callChatEvent(event, chat.getType(), null);
            return;
        }
        final long radiusSquared = chat.getRadius() * chat.getRadius();

        if (!event.getMessage().isEmpty()) {
            if (chat.getType() == ChatType.UNKNOWN) {
                if (!user.isAuthorized("essence.chat.local")) {
                    user.sendTl("notAllowedToLocal");
                    event.setCancelled(true);
                    return;
                }

                event.removeRecipients(player -> !ess.getUser(player).isAuthorized("essence.chat.receive.local"));
            } else {
                callChatEvent(event, chat.getType(), null);
                return;
            }
        }

        final Location loc = user.getLocation();
        final World world = loc.getWorld();

        final Set<Player> spyList = new HashSet<>();

        event.removeRecipients(player -> {
            final User onlineUser = ess.getUser(player);
            if (!onlineUser.equals(user)) {
                boolean abort = false;
                final Location playerLoc = onlineUser.getLocation();
                if (playerLoc.getWorld() != world) {
                    abort = true;
                } else {
                    final double delta = playerLoc.distanceSquared(loc);
                    if (delta > radiusSquared) {
                        abort = true;
                    }
                }
                if (abort) {
                    // The exempt node both socialspy paths ask for is the speaker's, so a bearer's local lines are
                    // kept out of a spy's ear here too.
                    if (onlineUser.isAuthorized("essence.chat.spy") && !user.isAuthorized("essence.chat.spy.exempt")) {
                        spyList.add(player);
                    }
                    return true;
                }
            }
            return false;
        });

        callChatEvent(event, ChatType.LOCAL, chat.getRadius());

        if (event.isCancelled()) {
            return;
        }

        if (event.recipients().size() < 2) {
            user.sendTl("localNoOne");
        }

        // Strip local chat prefix to preserve API behaviour
        final String localPrefix = tlLiteral("chatTypeLocal");
        String baseFormat = ess.getAdventureFacet().legacyToMini(event.getFormat());
        if (baseFormat.startsWith(localPrefix)) {
            baseFormat = baseFormat.substring(localPrefix.length());
        }

        final LocalChatSpyEvent spyEvent = new LocalChatSpyEvent(event.isAsynchronous(), event.getPlayer(), baseFormat, event.getMessage(), spyList);
        server.getPluginManager().callEvent(spyEvent);

        if (!spyEvent.isCancelled()) {
            final String legacyString = ess.getAdventureFacet().miniToLegacy(
                    String.format(spyEvent.getFormat(),
                            ess.getAdventureFacet().legacyToMini(user.getDisplayName()),
                            ess.getAdventureFacet().legacyToMiniWithUrls(ess.getAdventureFacet().escapeTags(spyEvent.getMessage()))));

            for (final Player onlinePlayer : spyEvent.getRecipients()) {
                onlinePlayer.sendMessage(legacyString);
            }
        }
    }

    /**
     * Re-create type-based chat event from the base chat event, call it and mirror changes back to the base chat event.
     * @param event Event based on which a type-based event will be created, and to which changes will be applied.
     * @param chatType Chat type which determines which event will be created and called.
     * @param radius If chat is a local chat, this is a non-squared radius used to calculate recipients, otherwise {@code null}.
     */
    protected void callChatEvent(final AbstractChatEvent event, final ChatType chatType, final Long radius) {
        final ChatEvent chatEvent;

        if (chatType == ChatType.LOCAL) {
            chatEvent = new LocalChatEvent(event.isAsynchronous(), event.getPlayer(), event.getFormat(), event.getMessage(), event.recipients(), radius);
        } else {
            chatEvent = new GlobalChatEvent(event.isAsynchronous(), chatType, event.getPlayer(), event.getFormat(), event.getMessage(), event.recipients());
        }

        server.getPluginManager().callEvent(chatEvent);

        event.removeRecipients(player -> !chatEvent.getRecipients().contains(player));
        for (final Player recipient : chatEvent.getRecipients()) {
            event.addRecipient(recipient);
        }

        event.setFormat(chatEvent.getFormat());
        event.setMessage(chatEvent.getMessage());
        event.setCancelled(chatEvent.isCancelled());
    }

    /**
     * Finalise the formatting stage of chat processing.
     * <p>
     * Handled at {@link org.bukkit.event.EventPriority#HIGHEST} during previews, and immediately after
     * {@link #handleChatFormat(AbstractChatEvent)} when previews are not available.
     */
    protected void handleChatPostFormat(AbstractChatEvent event) {
        if (isAborted(event)) {
            cache.clearProcessedChat(event.getPlayer());
        }
    }

    /**
     * Run costs for chat and clean up the cached {@link dev.essence.core.chat.processing.ChatProcessingCache.ProcessedChat}
     */
    protected void handleChatSubmit(AbstractChatEvent event) {
        if (isAborted(event)) {
            return;
        }

        // This file should handle charging the user for the action before returning control back
        charge(event, cache.getProcessedChat(event.getPlayer()));

        cache.clearProcessedChat(event.getPlayer());
        // Counted here rather than in a listener's own hook, because this stage is the one every chat listener -
        // Spigot's and Paper's - goes through, and a counter fed by one of them reports zero for the other.
        MetricsAccess.increment(this.ess, MetricsCatalog.KEY_CHAT_MESSAGES);
    }

    boolean isAborted(final AbstractChatEvent event) {
        return event.isCancelled();
    }

    ChatType getChatType(final User user, final String message) {
        if (message.isEmpty()) {
            //Ignore empty chat events generated by plugins
            return ChatType.UNKNOWN;
        }

        final char shoutPrefix = ess.getSettings().getChatShout();
        final char questionPrefix = ess.getSettings().getChatQuestion();

        final char prefix = message.charAt(0);
        final boolean singleChar = message.length() == 1;

        if (singleChar) {
            if (user.isToggleShout()) {
                return ChatType.SHOUT;
            }
            return ChatType.UNKNOWN;
        }

        if (prefix == questionPrefix && ess.getSettings().isChatQuestionEnabled()) {
            return ChatType.QUESTION;
        } else if (prefix == shoutPrefix || user.isToggleShout()) {
            return ChatType.SHOUT;
        } else {
            return ChatType.UNKNOWN;
        }
    }

    private void charge(final User user, final Trade charge) throws ChargeException {
        charge.charge(user);
    }

    boolean charge(final AbstractChatEvent event, final ChatProcessingCache.ProcessedChat chat) {
        try {
            charge(chat.getUser(), chat.getCharge());
        } catch (final ChargeException e) {
            ess.showError(chat.getUser().getSource(), e, "\\ chat " + chat.getLongType());
            event.setCancelled(true);
            return false;
        }
        return true;
    }

    protected interface ChatListener extends Listener {
        @SuppressWarnings("unused")
        void onPlayerChat(AsyncPlayerChatEvent event);
    }

}
