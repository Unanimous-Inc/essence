package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.Console;
import dev.essence.core.User;
import dev.essence.core.messaging.IMessageRecipient;
import dev.essence.core.textreader.SimpleTextPager;
import dev.essence.core.textreader.SimpleTranslatableText;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.DurationFormat;
import dev.essence.core.utils.FormatUtil;
import dev.essence.core.utils.MailItemCodec;
import dev.essence.core.utils.NumberUtil;
import dev.essence.core.utils.StringUtil;
import com.google.common.collect.Lists;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.metrics.MetricsAccess;
import dev.essence.core.metrics.MetricsCatalog;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.ListIterator;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.function.LongSupplier;

public class Commandmail extends EssenceCommand {
    /**
     * The span one sender's allowance of {@code mails-per-minute} mail is counted over.
     */
    static final long MAIL_WINDOW_MILLIS = 60_000L;

    /**
     * The console sends as one sender of its own, apart from every player.
     */
    private static final Object CONSOLE_SENDER = new Object();

    /**
     * Mail sent per sender in the window they count over, keyed by the sender's UUID or {@link #CONSOLE_SENDER}.
     * An entry is dropped once the minute it was opened in has run out, so this holds only the senders who mailed
     * within the last minute rather than every sender that ever did.
     */
    private static final Map<Object, MailWindow> mailWindows = new HashMap<>();

    /**
     * The clock the windows are measured against. {@code CommandmailTest} moves it forward rather than sleeping
     * through a minute, the way {@link dev.essence.core.User#checkMuteTimeout} takes the current time as an argument.
     */
    static LongSupplier clock = System::currentTimeMillis;

    private static final class MailWindow {
        private final long start;
        private int sent;

        private MailWindow(final long start) {
            this.start = start;
        }
    }

    public Commandmail() {
        super("mail");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (args.length >= 1 && "read".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.mail")) {
                throw new TranslatableException("noPerm", "essence.mail");
            }
            final ArrayList<MailMessage> mail = user.getMailMessages();
            if (mail == null || mail.size() == 0) {
                user.sendTl("noMail");
                throw new NoChargeException();
            }

            final SimpleTranslatableText input = new SimpleTranslatableText();
            final ListIterator<MailMessage> iterator = mail.listIterator();
            while (iterator.hasNext()) {
                final MailMessage mailObj = iterator.next();
                if (mailObj.isExpired()) {
                    iterator.remove();
                    continue;
                }
                input.addLine(ess.getMail().getMailTlKey(mailObj), ess.getMail().getMailTlArgs(mailObj));
                iterator.set(new MailMessage(true, mailObj.isLegacy(), mailObj.getSenderUsername(),
                        mailObj.getSenderUUID(), mailObj.getTimeSent(), mailObj.getTimeExpire(), mailObj.getMessage()));
            }

            if (input.getLines().isEmpty()) {
                storeMail(() -> user.setMailList(mail));
                user.sendTl("noMail");
                throw new NoChargeException();
            }

            final SimpleTextPager pager = new SimpleTextPager(input);
            pager.showPage(user.getSource(), args.length > 1 ? args[1] : null, commandLabel + " " + args[0]);

            user.sendTl("mailClear");
            storeMail(() -> user.setMailList(mail));
            return;
        }
        if (args.length >= 1 && "claim".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.mail.claim")) {
                throw new TranslatableException("noPerm", "essence.mail.claim");
            }
            claimAttachments(user);
            return;
        }
        if (args.length >= 3 && "send".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.mail.send")) {
                throw new TranslatableException("noPerm", "essence.mail.send");
            }

            refuseIfMuted(user);

            final User u;
            try {
                u = getPlayer(server, args[1], true, true);
            } catch (final PlayerNotFoundException e) {
                throw new TranslatableException("playerNeverOnServer", args[1]);
            }

            final String raw = getFinalArg(args, 2);
            final String[] parts = raw.trim().isEmpty() ? new String[0] : raw.trim().split("\\s+");
            String attachmentItem = null;
            BigDecimal attachmentMoney = null;
            int bodyEnd = parts.length;
            if (parts.length >= 2 && "-item".equalsIgnoreCase(parts[parts.length - 1])) {
                if (!user.isAuthorized("essence.mail.attach.item")) {
                    throw new TranslatableException("noPerm", "essence.mail.attach.item");
                }
                if (!ess.getSettings().isMailAttachmentsEnabled() || !ess.getSettings().isMailItemAttachmentEnabled()) {
                    throw new TranslatableException("mailAttachmentDisabled");
                }
                final ItemStack hand = user.getBase().getInventory().getItemInMainHand();
                if (hand == null || hand.getType() == Material.AIR) {
                    throw new TranslatableException("mailAttachmentNoItem");
                }
                try {
                    attachmentItem = MailItemCodec.encode(hand);
                } catch (final IOException refused) {
                    throw new TranslatableException("mailAttachmentItemInvalid");
                }
                bodyEnd = parts.length - 1;
            } else if (parts.length >= 3 && "-money".equalsIgnoreCase(parts[parts.length - 2])) {
                if (!user.isAuthorized("essence.mail.attach.money")) {
                    throw new TranslatableException("noPerm", "essence.mail.attach.money");
                }
                if (!ess.getSettings().isMailAttachmentsEnabled() || !ess.getSettings().isMailMoneyAttachmentEnabled()) {
                    throw new TranslatableException("mailAttachmentDisabled");
                }
                try {
                    attachmentMoney = NumberUtil.parseStringToBDecimalStrict(parts[parts.length - 1], Locale.getDefault());
                } catch (final Exception invalid) {
                    throw new TranslatableException("mailAttachmentInvalidMoney");
                }
                if (attachmentMoney.signum() <= 0) {
                    throw new TranslatableException("mailAttachmentInvalidMoney");
                }
                final BigDecimal most = ess.getSettings().getMaxMailMoneyAttachment();
                if (attachmentMoney.compareTo(most) > 0) {
                    throw new TranslatableException("mailAttachmentMoneyMaximum", NumberUtil.displayCurrency(most, ess));
                }
                if (user.getMoney().compareTo(attachmentMoney) < 0) {
                    throw new TranslatableException("mailAttachmentNotEnoughMoney");
                }
                bodyEnd = parts.length - 2;
            }
            final StringBuilder body = new StringBuilder();
            for (int i = 0; i < bodyEnd; i++) {
                if (i > 0) {
                    body.append(' ');
                }
                body.append(parts[i]);
            }
            if (body.length() == 0) {
                throw new TranslatableException("mailAttachmentNoMessage");
            }
            final String msg = FormatUtil.formatMessage(user, "essence.mail", StringUtil.sanitizeString(FormatUtil.stripFormat(body.toString())));
            if (msg.length() > 1000) {
                throw new TranslatableException("mailTooLong");
            }

            // Refused before the per-minute allowance is spent and before the sender is told anything was delivered:
            // the ignore check used to wrap only the delivery, so "Mail sent" went out for a mail that was dropped.
            refuseIfIgnoring(u, user);
            final String deliverItem = attachmentItem;
            final BigDecimal deliverMoney = attachmentMoney;
            if (deliverItem != null || deliverMoney != null) {
                deliver(user.getUUID(), () -> u.sendMail(user, msg, 0L, deliverItem, deliverMoney));
            } else {
                deliver(user.getUUID(), () -> u.sendMail(user, msg));
            }
            MetricsAccess.increment(ess, MetricsCatalog.KEY_MAIL_SENT);
            if (deliverItem != null) {
                user.getBase().getInventory().setItemInMainHand(null);
            }
            if (deliverMoney != null) {
                user.takeMoney(deliverMoney);
            }

            user.sendTl("mailSentTo", u.getDisplayName(), u.getName());
            user.sendMessage(msg);
            return;
        }
        if (args.length >= 4 && "sendtemp".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.mail.sendtemp")) {
                throw new TranslatableException("noPerm", "essence.mail.sendtemp");
            }

            refuseIfMuted(user);

            final User u;
            try {
                u = getPlayer(server, args[1], true, true);
            } catch (final PlayerNotFoundException e) {
                throw new TranslatableException("playerNeverOnServer", args[1]);
            }

            final long dateDiff = DateUtil.parseDateDiff(args[2], true);

            final String msg = FormatUtil.formatMessage(user, "essence.mail", StringUtil.sanitizeString(FormatUtil.stripFormat(getFinalArg(args, 3))));
            if (msg.length() > 1000) {
                throw new TranslatableException("mailTooLong");
            }

            refuseIfIgnoring(u, user);
            deliver(user.getUUID(), () -> u.sendMail(user, msg, dateDiff));
            MetricsAccess.increment(ess, MetricsCatalog.KEY_MAIL_SENT);

            user.sendTl("mailSentToExpire", u.getDisplayName(), DateUtil.formatDateDiff(dateDiff), u.getName());
            user.sendMessage(msg);
            return;
        }
        if (args.length > 1 && "sendall".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.mail.sendall")) {
                throw new TranslatableException("noPerm", "essence.mail.sendall");
            }
            refuseIfMuted(user);
            // The sender of record is the server, not the staff member who ran the fan-out: SendAll hands this
            // recipient to every mailbox it writes, so a player here put their own name on a server-wide notice. The
            // permission and the answer below stay with the invoking player.
            ess.runTaskAsynchronously(new SendAll(Console.getInstance(),
                    FormatUtil.formatMessage(user, "essence.mail",
                            StringUtil.sanitizeString(FormatUtil.stripFormat(getFinalArg(args, 1)))), 0,
                    refusals -> user.sendTl(refusals == 0 ? "mailSent" : "mailFanOutRefused", refusals)));
            return;
        }
        if (args.length >= 3 && "sendtempall".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.mail.sendtempall")) {
                throw new TranslatableException("noPerm", "essence.mail.sendtempall");
            }
            refuseIfMuted(user);
            ess.runTaskAsynchronously(new SendAll(Console.getInstance(),
                    FormatUtil.formatMessage(user, "essence.mail",
                            StringUtil.sanitizeString(FormatUtil.stripFormat(getFinalArg(args, 2)))), DateUtil.parseDateDiff(args[1], true),
                    refusals -> user.sendTl(refusals == 0 ? "mailSent" : "mailFanOutRefused", refusals)));
            return;
        }
        if (args.length >= 1 && "clear".equalsIgnoreCase(args[0])) {
            if (!user.isAuthorized("essence.mail")) {
                throw new TranslatableException("noPerm", "essence.mail");
            }
            User mailUser = user;
            int toRemove = -1;
            if (args.length > 1) {
                if (NumberUtil.isPositiveInt(args[1])) {
                    toRemove = Integer.parseInt(args[1]);
                } else if (!user.isAuthorized("essence.mail.clear.others")) {
                    throw new TranslatableException("noPerm", "essence.mail.clear.others");
                } else {
                    mailUser = getPlayer(ess.getServer(), user, args, 1, true);
                    if (args.length > 2 && NumberUtil.isPositiveInt(args[2])) {
                        toRemove = Integer.parseInt(args[2]);
                    }
                }
            }

            final ArrayList<MailMessage> mails = mailUser.getMailMessages();
            if (mails == null || mails.isEmpty()) {
                user.sendTl(mailUser == user ? "noMail" : "noMailOther", mailUser.getDisplayName());
                throw new NoChargeException();
            }

            if (toRemove > 0) {
                if (toRemove > mails.size()) {
                    user.sendTl("mailClearIndex", mails.size());
                    throw new NoChargeException();
                }
                mails.remove(toRemove - 1);
                storeMail(mailUser, mails);
            } else {
                storeMail(mailUser, null);
            }
            user.sendTl("mailCleared");
            return;
        }
        if (args.length >= 1 && "clearall".equalsIgnoreCase(args[0])){
            if (!user.isAuthorized("essence.mail.clearall")) {
                throw new TranslatableException("noPerm", "essence.mail.clearall");
            }

            ess.runTaskAsynchronously(new ClearAll(refusals -> user.sendTl(
                    refusals == 0 ? "mailClearedAll" : "mailFanOutRefused", refusals)));
            return;

        }
        throw new NotEnoughArgumentsException();
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length >= 1 && "read".equalsIgnoreCase(args[0])) {
            throw new TranslatableException("onlyPlayers", commandLabel + " read");
        } else if (args.length > 1 && "clear".equalsIgnoreCase(args[0])) {
            final User mailUser = getPlayer(server, args[1], true, true);
            final int toRemove = args.length > 2 ? NumberUtil.isPositiveInt(args[2]) ? Integer.parseInt(args[2]) : -1 : -1;

            final ArrayList<MailMessage> mails = mailUser.getMailMessages();
            if (mails == null || mails.isEmpty()) {
                sender.sendTl("noMailOther", mailUser.getDisplayName());
                throw new NoChargeException();
            }

            if (toRemove > 0) {
                if (toRemove > mails.size()) {
                    sender.sendTl("mailClearIndex", mails.size());
                    throw new NoChargeException();
                }
                mails.remove(toRemove - 1);
                storeMail(mailUser, mails);
            } else {
                storeMail(mailUser, null);
            }
            sender.sendTl("mailCleared");
            return;
        } else if (args.length >= 1 && "clearall".equalsIgnoreCase(args[0])){
            ess.runTaskAsynchronously(new ClearAll(refusals -> sender.sendTl(
                    refusals == 0 ? "mailClearedAll" : "mailFanOutRefused", refusals)));
            return;
        } else if (args.length >= 3 && "send".equalsIgnoreCase(args[0])) {
            final User u;
            try {
                u = getPlayer(server, args[1], true, true);
            } catch (final PlayerNotFoundException e) {
                throw new TranslatableException("playerNeverOnServer", args[1]);
            }
            deliver(CONSOLE_SENDER, () -> u.sendMail(Console.getInstance(), FormatUtil.replaceFormat(getFinalArg(args, 2))));
            sender.sendTl("mailSent");
            return;
        } else if (args.length >= 4 && "sendtemp".equalsIgnoreCase(args[0])) {
            final User u;
            try {
                u = getPlayer(server, args[1], true, true);
            } catch (final PlayerNotFoundException e) {
                throw new TranslatableException("playerNeverOnServer", args[1]);
            }
            final long dateDiff = DateUtil.parseDateDiff(args[2], true);
            deliver(CONSOLE_SENDER, () -> u.sendMail(Console.getInstance(), FormatUtil.replaceFormat(getFinalArg(args, 3)), dateDiff));
            sender.sendTl("mailSent");
            return;
        } else if (args.length >= 2 && "sendall".equalsIgnoreCase(args[0])) {
            ess.runTaskAsynchronously(new SendAll(Console.getInstance(), FormatUtil.replaceFormat(getFinalArg(args, 1)), 0,
                    refusals -> sender.sendTl(refusals == 0 ? "mailSent" : "mailFanOutRefused", refusals)));
            return;
        } else if (args.length >= 3 && "sendtempall".equalsIgnoreCase(args[0])) {
            final long dateDiff = DateUtil.parseDateDiff(args[1], true);
            ess.runTaskAsynchronously(new SendAll(Console.getInstance(), FormatUtil.replaceFormat(getFinalArg(args, 2)), dateDiff,
                    refusals -> sender.sendTl(refusals == 0 ? "mailSent" : "mailFanOutRefused", refusals)));
            return;
        } else if (args.length >= 2) {
            //allow sending from console without "send" argument, since it's the only thing the console can do
            final User u;
            try {
                u = getPlayer(server, args[0], true, true);
            } catch (final PlayerNotFoundException e) {
                throw new TranslatableException("playerNeverOnServer", args[0]);
            }
            deliver(CONSOLE_SENDER, () -> u.sendMail(Console.getInstance(), FormatUtil.replaceFormat(getFinalArg(args, 1))));
            sender.sendTl("mailSent");
            return;
        }
        throw new NotEnoughArgumentsException();
    }

    /**
     * Counts one mail against the sender's own allowance and reports whether it fits: every sender gets
     * {@code mails-per-minute} mail of their own in a window, and a window that has run out starts a new one. Windows
     * whose minute has passed are dropped on the way through, so the map holds only recent senders.
     */
    /**
     * Refuses a mail to a recipient who ignores the sender, before the per-minute allowance is spent and before the
     * sender is told anything was delivered.
     *
     * @param recipient the player the mail is for
     * @param sender the player writing it
     * @throws TranslatableException when the recipient ignores the sender
     */
    private static void refuseIfIgnoring(final User recipient, final User sender) throws TranslatableException {
        if (recipient.isIgnoredPlayer(sender)) {
            throw new TranslatableException("tradeIgnored");
        }
    }

    /**
     * Spends one of the sender's allowance and runs the delivery, giving the allowance back when the mailbox write is
     * refused.
     *
     * <p>The count follows the delivery: a sender whose only mail of the minute was refused has nothing in a mailbox,
     * and the retry the refusal itself invites is answered {@code mailDelay} unless the count is handed back.</p>
     *
     * @param sender the player's UUID or {@link #CONSOLE_SENDER}
     * @param delivery the mailbox write
     * @throws TranslatableException when the allowance is spent or the recipient's file refused the write
     */
    private void deliver(final Object sender, final Runnable delivery) throws TranslatableException {
        final int limit = ess.getSettings().getMailsPerMinute();
        final long wait = permitSend(sender, limit);
        if (wait > 0L) {
            throw new TranslatableException("mailDelay", DurationFormat.format(wait), String.valueOf(limit));
        }
        try {
            storeMail(delivery);
        } catch (final TranslatableException refused) {
            refundSend(sender);
            throw refused;
        }
    }

    /** Gives back the one mail {@link #permitSend} counted for a delivery that did not happen. */
    private static void refundSend(final Object sender) {
        synchronized (mailWindows) {
            final MailWindow window = mailWindows.get(sender);
            if (window != null && window.sent > 0) {
                window.sent--;
            }
        }
    }

    private static long permitSend(final Object sender, final int limit) {
        final long now = clock.getAsLong();
        synchronized (mailWindows) {
            final Iterator<Map.Entry<Object, MailWindow>> windows = mailWindows.entrySet().iterator();
            while (windows.hasNext()) {
                if (now - windows.next().getValue().start > MAIL_WINDOW_MILLIS) {
                    windows.remove();
                }
            }

            MailWindow window = mailWindows.get(sender);
            if (window == null) {
                window = new MailWindow(now);
                mailWindows.put(sender, window);
            }
            window.sent++;
            if (window.sent <= limit) {
                return 0L;
            }
            return Math.max(1L, MAIL_WINDOW_MILLIS - (now - window.start));
        }
    }

    /**
     * How many senders a window is being held for. Package-visible so a test can see a sender's entry go once their
     * minute has run out.
     */
    static int trackedSenders() {
        synchronized (mailWindows) {
            return mailWindows.size();
        }
    }

    /**
     * Writes one message into every mailbox the user map knows, for {@code /mail sendall} and
     * {@code /mail sendtempall}.
     *
     * <p>It honours no ignore: {@code /mail send} and {@code /mail sendtemp} refuse a recipient who ignores the
     * sender, and a fan-out does not, because a fan-out is the operator speaking to the whole server rather than one
     * player writing to another. A mass message that did honour ignores would be its own subcommand with its own
     * sentence for the mailboxes it left out, not a flag on this one — adding the check here would silently shrink
     * every server-wide notice and report the shrink as nothing.</p>
     */
    private class SendAll implements Runnable {
        private final IMessageRecipient messageRecipient;
        private final String message;
        private final long dateDiff;
        /** How many mailboxes refused their write, answered on the primary thread once the sweep has finished. */
        private final Consumer<Integer> answered;

        SendAll(IMessageRecipient messageRecipient, String message, long dateDiff, Consumer<Integer> answered) {
            this.messageRecipient = messageRecipient;
            this.message = message;
            this.dateDiff = dateDiff;
            this.answered = answered;
        }

        @Override
        public void run() {
            int refusals = 0;
            for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                final User user = ess.getUsers().loadUncachedUser(u);
                if (user != null) {
                    try {
                        user.sendMail(messageRecipient, message, dateDiff);
                    } catch (final IllegalStateException refused) {
                        // The sweep writes one account at a time: name the file that refused, carry on with the
                        // accounts after it, and count it so the sender hears about it too.
                        ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
                        refusals++;
                    }
                }
            }
            final int count = refusals;
            ess.scheduleSyncDelayedTask(() -> this.answered.accept(count));
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            final List<String> options = new ArrayList<>();
            if (user.isAuthorized("essence.mail")) {
                options.add("read");
                options.add("clear");
            }
            if (user.isAuthorized("essence.mail.claim")) {
                options.add("claim");
            }
            if (user.isAuthorized("essence.mail.send")) {
                options.add("send");
            }
            if (user.isAuthorized("essence.mail.sendtemp")) {
                options.add("sendtemp");
            }
            if (user.isAuthorized("essence.mail.sendall")) {
                options.add("sendall");
            }
            if (user.isAuthorized("essence.mail.sendtempall")) {
                options.add("sendtempall");
            }
            if (user.isAuthorized("essence.mail.clearall")){
                options.add("clearall");
            }
            return options;
        } else if (args.length == 2) {
            if ((args[0].equalsIgnoreCase("send") && user.isAuthorized("essence.mail.send")) || (args[0].equalsIgnoreCase("sendtemp") && user.isAuthorized("essence.mail.sendtemp")) || ((args[0].equalsIgnoreCase("clear"))&& user.isAuthorized("essence.mail.clear.others"))) {
                return getPlayers(user);
            } else if (args[0].equalsIgnoreCase("sendtempall") && user.isAuthorized("essence.mail.sendtempall")) {
                return COMMON_DATE_DIFFS;
            } else if (args[0].equalsIgnoreCase("read")) {
                final ArrayList<MailMessage> mail = user.getMailMessages();
                final int pages = mail != null ? (mail.size() / 9 + (mail.size() % 9 > 0 ? 1 : 0)) : 0;
                if (pages == 0) {
                    return Lists.newArrayList("0");
                } else {
                    final List<String> options = new ArrayList<>();
                    for (int i = 0; i < pages; i++) {
                        options.add(String.valueOf(i + 1));
                    }
                    return options;
                }
            } else if (args[0].equalsIgnoreCase("clear")) {
                final ArrayList<MailMessage> mail = user.getMailMessages();
                // We show up to 9 mails on a page, we don't need to autocomplete more than that...
                if (mail.size() >= 9) {
                    return Lists.newArrayList("1", "2", "3", "4", "5", "6", "7", "8", "9");
                } else {
                    final List<String> options = new ArrayList<>();
                    for (int i = 0; i < mail.size(); i++) {
                        options.add(String.valueOf(i + 1));
                    }
                    return options;
                }
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("sendtemp") && user.isAuthorized("essence.mail.sendtemp")) {
            return COMMON_DATE_DIFFS;
        }
        return Collections.emptyList();
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return Lists.newArrayList("send", "sendall", "sendtemp", "sendtempall", "clearall", "clear");
        } else if (args.length == 2) {
            if (args[0].equalsIgnoreCase("send") || args[0].equalsIgnoreCase("sendtemp") || args[0].equalsIgnoreCase("clear")) {
                return getPlayers(sender);
            } else if (args[0].equalsIgnoreCase("sendtempall")) {
                return COMMON_DATE_DIFFS;
            }
        } else if (args.length == 3 && args[0].equalsIgnoreCase("sendtemp")) {
            return COMMON_DATE_DIFFS;
        }
        return Collections.emptyList();
    }

    private void claimAttachments(final User user) throws TranslatableException {
        final ArrayList<MailMessage> mail = user.getMailMessages();
        if (mail == null || mail.isEmpty()) {
            user.sendTl("mailClaimNothing");
            return;
        }
        MailMessage target = null;
        int index = -1;
        for (int i = 0; i < mail.size(); i++) {
            final MailMessage candidate = mail.get(i);
            if (!candidate.isExpired() && candidate.hasAttachment()) {
                target = candidate;
                index = i;
                break;
            }
        }
        if (target == null) {
            user.sendTl("mailClaimNothing");
            return;
        }
        final ArrayList<MailMessage> updated = new ArrayList<>(mail);
        updated.set(index, new MailMessage(true, target.isLegacy(), target.getSenderUsername(), target.getSenderUUID(),
                target.getTimeSent(), target.getTimeExpire(), target.getMessage(), null, null));
        if (target.getAttachmentMoney() != null) {
            storeMail(() -> user.setMailList(updated));
            try {
                user.giveMoney(target.getAttachmentMoney());
            } catch (final dev.essence.legacy.api.MaxMoneyException refused) {
                throw new TranslatableException("mailAttachmentClaimMoneyLimit");
            }
            user.sendTl("mailAttachmentClaimedMoney", NumberUtil.displayCurrency(target.getAttachmentMoney(), ess));
            return;
        }
        final ItemStack item;
        try {
            item = MailItemCodec.decode(target.getAttachmentItem());
        } catch (final IOException refused) {
            throw new TranslatableException("mailAttachmentItemInvalid");
        }
        final PlayerInventory inventory = user.getBase().getInventory();
        if (!hasStorageRoom(inventory, item)) {
            throw new TranslatableException("mailClaimInventoryFull");
        }
        storeMail(() -> user.setMailList(updated));
        inventory.addItem(item);
        user.sendTl("mailAttachmentClaimedItem", MailItemCodec.label(item), item.getAmount());
    }

    private static boolean hasStorageRoom(final PlayerInventory inventory, final ItemStack item) {
        for (final ItemStack stack : inventory.getStorageContents()) {
            if (stack == null || stack.getType() == Material.AIR) {
                return true;
            }
            if (stack.isSimilar(item) && stack.getAmount() + item.getAmount() <= stack.getMaxStackSize()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Runs one mailbox write and answers the sender when the player's file refuses it.
     *
     * <p>{@code User#setMailList} writes before it serves, so a refusal here means the recipient's mailbox is what it
     * was and nothing was delivered - which is the sender's business, not a log line. The send service goes through
     * this too, because it writes the same setter: without it a refused delivery surfaces as the command framework's
     * internal error rather than as the reason.</p>
     *
     * @param write the mailbox write to run
     */
    private void storeMail(final Runnable write) throws TranslatableException {
        try {
            write.run();
        } catch (final IllegalStateException refused) {
            ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
            throw new TranslatableException(refused, "errorWithMessage", refused.getMessage());
        }
    }

    /**
     * The same for a mailbox the caller already holds, so a caller whose target or list is reassigned further up does
     * not have to copy it into a final local to satisfy a lambda.
     *
     * @param target the player whose mailbox is written
     * @param mailbox the mailbox to store, or {@code null} for an empty one
     * @throws TranslatableException when the file refused the write, naming the reason
     */
    private void storeMail(final User target, final ArrayList<MailMessage> mailbox) throws TranslatableException {
        storeMail(() -> target.setMailList(mailbox));
    }

    private class ClearAll implements Runnable {
        /** How many mailboxes refused their write, answered on the primary thread once the sweep has finished. */
        private final Consumer<Integer> answered;

        ClearAll(final Consumer<Integer> answered) {
            this.answered = answered;
        }

        @Override
        public void run() {
            int refusals = 0;
            for (UUID u : ess.getUsers().getAllUserUUIDs()) {
                final User user = ess.getUsers().loadUncachedUser(u);
                if (user != null) {
                    try {
                        user.setMailList(null);
                    } catch (final IllegalStateException refused) {
                        // This runs off the primary thread: name the file that refused, carry on through the rest of
                        // the accounts, and count it so the sender hears about it.
                        ess.getLogger().log(Level.WARNING, refused.getMessage(), refused);
                        refusals++;
                    }
                }
            }
            final int count = refusals;
            ess.scheduleSyncDelayedTask(() -> this.answered.accept(count));
        }
    }

    private static void refuseIfMuted(final User user) throws TranslatableException {
        if (user.isMuted()) {
            final String dateDiff = user.getMuteTimeout() > 0 ? DateUtil.formatDateDiff(user.getMuteTimeout()) : null;
            if (dateDiff == null) {
                throw new TranslatableException(user.hasMuteReason() ? "voiceSilencedReason" : "voiceSilenced", user.getMuteReason());
            }
            throw new TranslatableException(user.hasMuteReason() ? "voiceSilencedReasonTime" : "voiceSilencedTime", dateDiff, user.getMuteReason());
        }
    }
}
