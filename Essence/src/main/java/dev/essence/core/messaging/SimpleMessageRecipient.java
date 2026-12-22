package dev.essence.core.messaging;

import dev.essence.core.IEssence;
import dev.essence.core.IUser;
import dev.essence.core.User;
import dev.essence.core.adventure.AdventureUtil;
import dev.essence.legacy.api.events.PrivateMessagePreSendEvent;
import dev.essence.legacy.api.events.PrivateMessageSentEvent;
import org.bukkit.entity.Player;

import java.lang.ref.WeakReference;
import java.util.UUID;

import static dev.essence.core.I18n.tlLiteral;

/**
 * Represents a simple reusable implementation of {@link IMessageRecipient}. This class provides functionality for the following methods:
 * <ul>
 *     <li>{@link IMessageRecipient#sendMessage(IMessageRecipient, String)}</li>
 *     <li>{@link IMessageRecipient#onReceiveMessage(IMessageRecipient, String)}</li>
 *     <li>{@link IMessageRecipient#getReplyRecipient()}</li>
 *     <li>{@link IMessageRecipient#setReplyRecipient(IMessageRecipient)}</li>
 * </ul>
 *
 * <b>The given {@code parent} must implement the following methods to prevent overflow:</b>
 * <ul>
 *     <li>{@link IMessageRecipient#sendMessage(String)}</li>
 *     <li>{@link IMessageRecipient#getName()}</li>
 *     <li>{@link IMessageRecipient#getDisplayName()}</li>
 *     <li>{@link IMessageRecipient#isReachable()}</li>
 * </ul>
 * <p>
 * The reply-recipient is wrapped in a {@link WeakReference}.
 */
public class SimpleMessageRecipient implements IMessageRecipient {

    private final IEssence ess;
    private final IMessageRecipient parent;

    private long lastMessageMs;
    private WeakReference<IMessageRecipient> replyRecipient;

    public SimpleMessageRecipient(final IEssence ess, final IMessageRecipient parent) {
        this.ess = ess;
        this.parent = parent;
    }

    protected static User getUser(final IMessageRecipient recipient) {
        if (recipient instanceof SimpleMessageRecipient) {
            return ((SimpleMessageRecipient) recipient).parent instanceof User ? (User) ((SimpleMessageRecipient) recipient).parent : null;
        }
        return recipient instanceof User ? (User) recipient : null;
    }

    @Override
    public void sendMessage(final String message) {
        this.parent.sendMessage(message);
    }

    @Override
    public void sendTl(String tlKey, Object... args) {
        this.parent.sendTl(tlKey, args);
    }

    @Override
    public String tlSender(String tlKey, Object... args) {
        return this.parent.tlSender(tlKey, args);
    }

    @Override
    public String getName() {
        return this.parent.getName();
    }

    @Override
    public UUID getUUID() {
        return this.parent.getUUID();
    }

    @Override
    public String getDisplayName() {
        return this.parent.getDisplayName();
    }

    @Override
    public MessageResponse sendMessage(final IMessageRecipient recipient, String message) {
        final PrivateMessagePreSendEvent preSendEvent = new PrivateMessagePreSendEvent(parent, recipient, message);
        ess.getServer().getPluginManager().callEvent(preSendEvent);
        if (preSendEvent.isCancelled()) {
            // A plugin refused the whisper before anyone could receive it, and this is the only place that knows:
            // the response never reaches the switch below, so without a word here the sender is answered nothing at
            // all and cannot tell a refusal from a message still in flight.
            sendTl("cancelledByAPlugin");
            return MessageResponse.EVENT_CANCELLED;
        }

        message = preSendEvent.getMessage();

        final User senderUser = getUser(this);
        // A muted player must not have their message delivered to the recipient. However, social spies
        // may still observe the attempted message (see the socialspy-listen-muted-players setting).
        // Note: PrivateMessageSentEvent is intentionally not fired here so the message is not relayed
        // elsewhere (e.g. to Discord) as though it had actually been delivered.
        if (senderUser != null && senderUser.isMuted()) {
            sendSocialSpy(recipient, message, SpyKind.MUTED);
            senderUser.notifyMuted();
            return MessageResponse.SENDER_MUTED;
        }

        final MessageResponse messageResponse = recipient.onReceiveMessage(this.parent, message);
        switch (messageResponse) {
            case UNREACHABLE:
                sendTl("recentlyForeverAlone", recipient.getDisplayName());
                break;
            case MESSAGES_IGNORED:
                sendTl("msgIgnore", recipient.getDisplayName());
                sendSocialSpy(recipient, message, SpyKind.IGNORED);
                break;
            case SENDER_IGNORED:
                // The recipient dropped it without a word, so the sender is told rather than left believing the
                // message went through. Same sentence /tpa, /tpahere and /mail answer this refusal with.
                sendTl("tradeIgnored");
                sendSocialSpy(recipient, message, SpyKind.IGNORED);
                break;
            // When this recipient is AFK, notify the sender. Then, proceed to send the message.
            case SUCCESS_BUT_AFK:
                // Currently, only IUser can be afk, so we unsafely cast to get the afk message.
                if (((IUser) recipient).getAfkMessage() != null) {
                    sendTl("userAFKWithMessage", recipient.getDisplayName(), ((IUser) recipient).getAfkMessage());
                } else {
                    sendTl("userAFK", recipient.getDisplayName());
                }
                // fall through
            default:
                sendTl("msgFormat", AdventureUtil.parsed(tlSender("meSender")), recipient.getDisplayName(), message);

                // Better Social Spy
                sendSocialSpy(recipient, message, SpyKind.DELIVERED);
                break;
        }
        // If the message was a success, set this sender's reply-recipient to the current recipient.
        if (messageResponse.isSuccess()) {
            setReplyRecipient(recipient);
        }

        final PrivateMessageSentEvent sentEvent = new PrivateMessageSentEvent(parent, recipient, message, messageResponse);
        ess.getServer().getPluginManager().callEvent(sentEvent);

        return messageResponse;
    }

    /** What became of a message, as a spy line names it: a delivered message needs no marker of its own. */
    private enum SpyKind {
        DELIVERED("socialSpyPrefix"),
        MUTED("socialSpyMutedPrefix"),
        IGNORED("socialSpyIgnoredPrefix");

        private final String prefixKey;

        SpyKind(final String prefixKey) {
            this.prefixKey = prefixKey;
        }
    }

    /**
     * Shows a private message to all online social spies, unless either party is exempt from being spied on.
     *
     * @param recipient the recipient of the private message
     * @param message   the message that was sent
     * @param kind      what became of the message; a refused one is shown with the reason it was refused, because a
     *                  spy who cannot tell a refusal from a delivery is reading a claim that never happened
     */
    private void sendSocialSpy(final IMessageRecipient recipient, final String message, final SpyKind kind) {
        if (!ess.getSettings().isSocialSpyMessages()) {
            return;
        }
        if (kind == SpyKind.MUTED && !ess.getSettings().getSocialSpyListenMutedPlayers()) {
            return;
        }

        final User senderUser = getUser(this);
        final User recipientUser = getUser(recipient);
        // Don't spy on chats involving socialspy exempt players. A recipient that is not a player - the console is
        // the one - holds no node to be exempt with, so only a party that has a user is asked.
        if (senderUser == null // not null if player.
                || senderUser.isAuthorized("essence.chat.spy.exempt")
                || (recipientUser != null && recipientUser.isAuthorized("essence.chat.spy.exempt"))) {
            return;
        }

        final String senderName = ess.getSettings().isSocialSpyDisplayNames() ? getDisplayName() : getName();
        final String recipientName = ess.getSettings().isSocialSpyDisplayNames() ? recipient.getDisplayName() : recipient.getName();
        final String prefix = kind == SpyKind.MUTED ? tlSender(kind.prefixKey) : tlLiteral(kind.prefixKey);
        for (final User onlineUser : ess.getOnlineUsers()) {
            if (onlineUser.isSocialSpyEnabled()
                    // Don't send socialspy messages to message sender/receiver to prevent spam
                    && !onlineUser.equals(senderUser)
                    && !onlineUser.equals(recipient)) {
                onlineUser.sendComponent(ess.getAdventureFacet().deserializeMiniMessage(prefix + tlLiteral("socialSpyMsgFormat", senderName, recipientName, message)));
            }
        }
    }

    @Override
    public MessageResponse onReceiveMessage(final IMessageRecipient sender, final String message) {
        if (!isReachable()) {
            return MessageResponse.UNREACHABLE;
        }

        final User user = getUser(this);
        boolean afk = false;
        boolean isLastMessageReplyRecipient = ess.getSettings().isLastMessageReplyRecipient();
        if (user != null) {
            if (user.isIgnoreMsg() && sender instanceof IUser && !((IUser) sender).isAuthorized("essence.msgtoggle.bypass")) { // Don't ignore console and senders with permission
                return MessageResponse.MESSAGES_IGNORED;
            }
            afk = user.isAfk();
            isLastMessageReplyRecipient = user.isLastMessageReplyRecipient();
            // Check whether this recipient ignores the sender, only if the sender is not the console.
            if (sender instanceof IUser && user.isIgnoredPlayer((IUser) sender)) {
                return MessageResponse.SENDER_IGNORED;
            }
        }
        // Display the formatted message to this recipient.
        sendTl("msgFormat", sender.getDisplayName(), AdventureUtil.parsed(tlSender("meRecipient")), message);

        if (isLastMessageReplyRecipient) {
            // If this recipient doesn't have a reply recipient, initiate by setting the first
            // message sender to this recipient's replyRecipient.
            final long timeout = ess.getSettings().getLastMessageReplyRecipientTimeout() * 1000;
            if (getReplyRecipient() == null || !getReplyRecipient().isReachable()
                || System.currentTimeMillis() - this.lastMessageMs > timeout) {
                setReplyRecipient(sender);
            }
        } else { // Old message functionality, always set the reply recipient to the last person who sent us a message.
            setReplyRecipient(sender);
        }
        this.lastMessageMs = System.currentTimeMillis();
        return afk ? MessageResponse.SUCCESS_BUT_AFK : MessageResponse.SUCCESS;
    }

    @Override
    public boolean isReachable() {
        return this.parent.isReachable();
    }

    /**
     * {@inheritDoc}
     * <p>
     * <b>This {@link dev.essence.core.messaging.SimpleMessageRecipient} implementation stores the a weak reference to the recipient.</b>
     */
    @Override
    public IMessageRecipient getReplyRecipient() {
        return replyRecipient == null ? null : replyRecipient.get();
    }

    /**
     * {@inheritDoc}
     * <p>
     * <b>This {@link dev.essence.core.messaging.SimpleMessageRecipient} implementation stores the a weak reference to the recipient.</b>
     */
    @Override
    public void setReplyRecipient(final IMessageRecipient replyRecipient) {
        this.replyRecipient = new WeakReference<>(replyRecipient);
    }

    @Override
    public boolean isHiddenFrom(Player player) {
        return parent.isHiddenFrom(player);
    }
}
