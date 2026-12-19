package dev.essence.core.signs;

import dev.essence.core.User;
import dev.essence.legacy.api.IEssence;
import dev.essence.api.v2.services.mail.MailMessage;

import java.util.ArrayList;
import java.util.ListIterator;

public class SignMail extends EssenceSign {
    public SignMail() {
        super("Mail");
    }

    @Override
    protected boolean onSignInteract(final ISign sign, final User player, final String username, final IEssence ess) throws SignException {
        final ArrayList<MailMessage> mail = player.getMailMessages();

        final ListIterator<MailMessage> iterator = mail.listIterator();
        boolean hadMail = false;
        while (iterator.hasNext()) {
            final MailMessage mailObj = iterator.next();
            if (mailObj.isExpired()) {
                iterator.remove();
                continue;
            }
            hadMail = true;
            player.sendMessage(ess.getMail().getMailLine(mailObj));
            iterator.set(new MailMessage(true, mailObj.isLegacy(), mailObj.getSenderUsername(),
                    mailObj.getSenderUUID(), mailObj.getTimeSent(), mailObj.getTimeExpire(), mailObj.getMessage()));
        }

        if (!hadMail) {
            player.sendTl("noNewMail");
            return false;
        }
        try {
            player.setMailList(mail);
        } catch (final IllegalStateException refused) {
            // The sign has no queue to wait on and nobody to charge: say the mailbox would not take the read marks
            // rather than leave the click on an unhandled error that reads as a broken sign.
            throw new SignException(refused, "errorWithMessage", refused.getMessage());
        }

        player.sendTl("markMailAsRead");
        return true;
    }
}
