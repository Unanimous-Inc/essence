package dev.essence.core;

import dev.essence.legacy.api.IUser;
import dev.essence.api.v2.events.UserMailEvent;
import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.api.v2.services.mail.MailSender;
import dev.essence.api.v2.services.mail.MailService;
import dev.essence.core.utils.MailItemCodec;
import dev.essence.core.utils.NumberUtil;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.ServicePriority;

import java.io.IOException;
import java.math.BigDecimal;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.logging.Level;

import static dev.essence.core.I18n.tlLiteral;

public class MailServiceImpl implements MailService {
    private final transient ThreadLocal<SimpleDateFormat> df = ThreadLocal.withInitial(() -> new SimpleDateFormat("yyyy/MM/dd HH:mm"));
    private final IEssence ess;

    public MailServiceImpl(IEssence ess) {
        this.ess = ess;
        ess.getServer().getServicesManager().register(MailService.class, this, ess, ServicePriority.Normal);
    }

    @Override
    public void sendMail(IUser recipient, MailSender sender, String message) {
        sendMail(recipient, sender, message, 0L);
    }

    @Override
    public void sendMail(IUser recipient, MailSender sender, String message, long expireAt) {
        sendMail(recipient, sender, message, expireAt, null, null);
    }

    @Override
    public void sendMail(IUser recipient, MailSender sender, String message, long expireAt, String attachmentItem, BigDecimal attachmentMoney) {
        sendMail(recipient, new MailMessage(false, false, sender.getName(), sender.getUUID(), System.currentTimeMillis(), expireAt, message, attachmentItem, attachmentMoney));
    }

    @Override
    public void sendLegacyMail(IUser recipient, String message) {
        sendMail(recipient, new MailMessage(false, true, null, null, 0L, 0L, message));
    }

    private void sendMail(IUser recipient, MailMessage message) {
        final UserMailEvent event = new UserMailEvent(recipient, message);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }

        final ArrayList<MailMessage> messages = recipient.getMailMessages();
        messages.add(0, message);
        try {
            recipient.setMailList(messages);
        } catch (final IllegalStateException refused) {
            // The refusal stays the caller's to answer - /mail send and /mail sendall report it to their sender and
            // give the allowance back on it - but the recipient is not online to hear it, so the console is the only
            // place an operator can see that a message was lost.
            Essence.getWrappedLogger().log(Level.WARNING, "the mail for " + recipient.getName() + " ("
                    + recipient.getUUID() + ") was not saved: " + messages.size()
                    + (messages.size() == 1 ? " message" : " messages")
                    + " in the mailbox could not be written, so the message is lost", refused);
            throw refused;
        }
    }

    @Override
    public String getMailLine(MailMessage mail) {
        final String message = displayMessage(mail);
        if (mail.isLegacy()) {
            return tlLiteral("mailMessage", message);
        }

        final String expire = mail.getTimeExpire() != 0 ? "Timed" : "";
        return tlLiteral((mail.isRead() ? "mailFormatNewRead" : "mailFormatNew") + expire, df.get().format(new Date(mail.getTimeSent())), mail.getSenderUsername(), message);
    }

    @Override
    public String getMailTlKey(MailMessage message) {
        if (message.isLegacy()) {
            return "mailMessage";
        }

        final String expire = message.getTimeExpire() != 0 ? "Timed" : "";
        return (message.isRead() ? "mailFormatNewRead" : "mailFormatNew") + expire;
    }

    @Override
    public Object[] getMailTlArgs(MailMessage message) {
        if (message.isLegacy()) {
            return new Object[] {message.getMessage()};
        }
        return new Object[] {df.get().format(new Date(message.getTimeSent())), message.getSenderUsername(), displayMessage(message)};
    }

    private String displayMessage(final MailMessage message) {
        final StringBuilder body = new StringBuilder(message.getMessage() == null ? "" : message.getMessage());
        if (message.getAttachmentItem() != null) {
            try {
                final ItemStack item = MailItemCodec.decode(message.getAttachmentItem());
                body.append(tlLiteral("mailAttachmentItem", MailItemCodec.label(item), item.getAmount()));
            } catch (final IOException refused) {
                body.append(tlLiteral("mailAttachmentItem", "Item", 1));
            }
        } else if (message.getAttachmentMoney() != null) {
            body.append(tlLiteral("mailAttachmentMoney", NumberUtil.displayCurrency(message.getAttachmentMoney(), this.ess)));
        }
        return body.toString();
    }
}
