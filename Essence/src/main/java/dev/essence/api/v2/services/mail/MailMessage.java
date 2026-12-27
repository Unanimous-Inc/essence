package dev.essence.api.v2.services.mail;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * An immutable representation of a message sent as mail.
 */
public class MailMessage {
    private final boolean read;
    private final boolean legacy;
    private final String senderName;
    private final UUID senderId;
    private final long timestamp;
    private final long expire;
    private final String message;
    private final String attachmentItem;
    private final BigDecimal attachmentMoney;

    public MailMessage(boolean read, boolean legacy, String sender, UUID uuid, long timestamp, long expire, String message) {
        this(read, legacy, sender, uuid, timestamp, expire, message, null, null);
    }

    /**
     * Creates a mail message with an optional item or money attachment.
     *
     * @param read whether the recipient has read this mail.
     * @param legacy whether this mail is a legacy-format message.
     * @param sender the sender's username at send time.
     * @param uuid the sender's UUID, or null.
     * @param timestamp the epoch millisecond when the mail was sent.
     * @param expire the epoch millisecond when the mail expires, or 0.
     * @param message the message body.
     * @param attachmentItem the encoded item attachment, or null.
     * @param attachmentMoney the money attachment, or null.
     */
    public MailMessage(boolean read, boolean legacy, String sender, UUID uuid, long timestamp, long expire, String message,
            String attachmentItem, BigDecimal attachmentMoney) {
        this.read = read;
        this.legacy = legacy;
        this.senderName = sender;
        this.senderId = uuid;
        this.timestamp = timestamp;
        this.expire = expire;
        this.message = message;
        this.attachmentItem = attachmentItem;
        this.attachmentMoney = attachmentMoney;
    }

    /**
     * Checks if this message has been read by its recipient yet.
     * @return true if this message has been read.
     */
    public boolean isRead() {
        return read;
    }

    /**
     * Checks if this message was created via legacy api or converted from legacy format.
     *
     * A legacy messages only contains data for the read state and message.
     * @see #isRead()
     * @see #getMessage()
     * @return true if this message is a legacy message.
     */
    public boolean isLegacy() {
        return legacy;
    }

    /**
     * Gets the sender's username at the time of sending the message.
     * @return The sender's username.
     */
    public String getSenderUsername() {
        return senderName;
    }

    /**
     * Gets the sender's {@link UUID} or null if the sender does not have a UUID.
     * @return The sender's {@link UUID} or null.
     */
    public UUID getSenderUUID() {
        return senderId;
    }

    /**
     * Gets the millisecond epoch time when the message was sent.
     * @return The epoch time when message was sent.
     */
    public long getTimeSent() {
        return timestamp;
    }

    /**
     * Gets the millisecond epoch at which this message will expire and no longer been shown to the user.
     * @return The epoch time when the message will expire.
     */
    public long getTimeExpire() {
        return expire;
    }

    /**
     * Gets the message content for normal mail or the entire mail format for legacy mail.
     * @see #isLegacy()
     * @return The mail content or format.
     */
    public String getMessage() {
        return message;
    }

    /**
     * Gets the encoded item attachment carried by this mail, or null when no item is attached.
     *
     * @return the encoded item attachment, or null.
     */
    public String getAttachmentItem() {
        return this.attachmentItem;
    }

    /**
     * Gets the money amount attached to this mail, or null when no money is attached.
     *
     * @return the attached money amount, or null.
     */
    public BigDecimal getAttachmentMoney() {
        return this.attachmentMoney;
    }

    /**
     * Checks whether this mail carries an item or a money attachment.
     *
     * @return true when either attachment is present.
     */
    public boolean hasAttachment() {
        return this.attachmentItem != null || this.attachmentMoney != null;
    }

    /**
     * Helper method to check if this mail has expired and should not been shown to the recipient.
     * @return true if this mail has expired.
     */
    public boolean isExpired() {
        if (getTimeExpire() == 0L) {
            return false;
        }
        return System.currentTimeMillis() >= getTimeExpire();
    }
}
