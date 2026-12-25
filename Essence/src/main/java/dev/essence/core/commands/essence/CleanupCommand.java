package dev.essence.core.commands.essence;

import dev.essence.core.CommandSource;
import dev.essence.core.Jails;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceTreeNode;
import dev.essence.core.utils.DateUtil;
import dev.essence.core.utils.FloatUtil;
import dev.essence.core.utils.NumberUtil;
import dev.essence.legacy.api.TranslatableException;
import com.google.common.collect.Lists;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

public class CleanupCommand extends EssenceTreeNode {

    @Override
    protected List<String> permissions() {
        return Collections.singletonList("essence.essence.cleanup");
    }

    /**
     * Day-scale values for the {@code <days>} argument.
     *
     * <p>{@code run} reads {@code args[0]} as days ({@code daysArg * 24L * 60L * 60L * 1000L} at :78), so the
     * seconds-shaped list this used to offer - {@code 1, 60, 600, 3600, 86400} - taught numbers that mean 60 days and
     * 86,400 days. Every one of them was accepted, which is why nothing refused them and nothing caught it.</p>
     */
    private static final List<String> DAY_SCALES = Lists.newArrayList("1", "7", "14", "30");

    /** The audit file is rotated once it passes this size, so a nightly run cannot grow it without bound. */
    private static final long AUDIT_LIMIT_BYTES = 256L * 1024L;
    /** The one generation kept beside it. */
    private static final String AUDIT_ROTATED = "cleanup-audit.log.1";

    public CleanupCommand() {
        super("cleanup");
    }

    @Override
    protected void run(final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (!sender.isAuthorized("essence.essence.cleanup")) {
            sender.sendTl("noPerm", "essence.essence.cleanup");
            return;
        }

        if (args.length < 1 || !NumberUtil.isInt(args[0]) || Long.parseLong(args[0]) < 0) {
            // A negative day count makes the millisecond threshold negative, so timeDiff < milliDays never holds:
            // the sweep erased every dormant account holding nothing though the admin typed a count the command
            // cannot mean, and the same usage line already answers a days argument it cannot read.
            sendCleanupUsage(sender, commandLabel);
            return;
        }

        final long daysArg = Long.parseLong(args[0]);
        final double moneyArg = args.length >= 2 ? parseMoneyArg(args[1]) : 0;
        final int homesArg = args.length >= 3 ? parseHomesArg(args[2]) : 0;

        sender.sendTl("cleaning");

        ess.runTaskAsynchronously(() -> {
            final long currTime = System.currentTimeMillis();
            final AtomicInteger erased = new AtomicInteger();
            for (final UUID u : ess.getUsers().getAllUserUUIDs()) {
                final User user = ess.getUsers().loadUncachedUser(u);
                if (user == null) {
                    continue;
                }

                // A record with no login at all reads as the oldest last-seen there is, rather than as something to
                // write: the scan used to stamp currTime onto it, which skipped the account on this run and on every
                // run after it, so the one write it made guaranteed the account could never be cleaned. An account
                // nobody can date is exactly what this command is for, and the money and home thresholds below still
                // keep anything with something to lose.
                long lastLog = user.getLastLogout();
                if (lastLog == 0) {
                    lastLog = user.getLastLogin();
                }

                if (user.isNPC()) {
                    continue;
                }

                // A record in use right now is not a cleanup candidate, whatever it says about the last session. An
                // online player's file still carries the logout time of the session before, and a player in their first
                // session has no timestamp at all - which the rule above reads as the oldest last-seen there is. Either
                // way the scan would delete the file from under someone standing in the world, and UserData#reset drops
                // the cache entry with it, so the instance they keep playing on writes a ghost record back when they
                // leave. The server is asked by UUID; a name can have been changed since the record was made.
                if (ess.getServer().getPlayer(u) != null) {
                    continue;
                }

                final long timeDiff = currTime - lastLog;
                final long milliDays = daysArg * 24L * 60L * 60L * 1000L;
                final int homeCount = user.getHomes().size();
                final double moneyCount = user.getMoney().doubleValue();

                if (timeDiff < milliDays || homeCount > homesArg || moneyCount > moneyArg) {
                    continue;
                }

                if (ess.getSettings().isDebug()) {
                    ess.getLogger().info("Deleting user: " + user.getName() + " Money: " + moneyCount + " Homes: " + homeCount + " Last seen: " + DateUtil.formatDateDiff(lastLog));
                }

                user.reset();
                erased.incrementAndGet();
            }
            // The scan is the only thing that knows what it erased, and it ran on a task the sender never sees: this
            // line is the record of who ran a deletion over how many records, whether or not anyone watched chat.
            final String audit = "cleanup by " + sender.getDisplayName() + " (" + daysArg + " days, money <= " + moneyArg
                    + ", homes <= " + homesArg + ") erased " + erased.get() + " dormant records.";
            ess.getLogger().info(audit);
            this.appendAudit(ess.getDataFolder(), audit);
            Jails.runOnPrimaryThread(ess, () -> {
                sender.sendTl("cleaned");
                sender.sendTl("cleanedCount", Integer.toString(erased.get()));
            });
        });
    }

    private static void sendCleanupUsage(final CommandSource sender, final String commandLabel) {
        sender.sendMessage("This sub-command will delete users who haven't logged in in the last <days> days.");
        sender.sendMessage("Optional parameters define the minimum amount required to prevent deletion.");
        sender.sendMessage("Unless you define larger default values, this command will ignore people who have more than 0 money/homes.");
        sender.sendMessage("/" + commandLabel + " cleanup <days> [money] [homes]");
    }

    /**
     * Appends one line to the audit file beside the plugin's other data.
     *
     * <p>A server's own log is rotated and filtered, so the only per-run record of a deletion is kept where a
     * deletion's record belongs: a file of its own, one line per run, never rewritten.</p>
     *
     * @param dataFolder the plugin's data folder
     * @param line the line to keep
     */
    private void appendAudit(final File dataFolder, final String line) {
        final File file = new File(dataFolder, "cleanup-audit.log");
        try {
            // Bounded, because a nightly cleanup on a busy server otherwise writes this file forever: the generation
            // that filled up is kept as cleanup-audit.log.1 and replaced by the next one, so the record stays recent
            // and the disk cost stays at two generations.
            if (file.isFile() && file.length() > AUDIT_LIMIT_BYTES) {
                Files.move(file.toPath(), new File(dataFolder, AUDIT_ROTATED).toPath(),
                        StandardCopyOption.REPLACE_EXISTING);
            }
            Files.write(file.toPath(), (line + System.lineSeparator()).getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (final IOException refused) {
            // The audit is a witness, not a participant: a data folder that refuses the line must not turn a cleanup
            // that already erased records into a failure, and it must not put them back.
            ess.getLogger().warning("Could not append to " + file + ": " + refused.getMessage()
                    + " - the cleanup itself is unaffected");
        }
    }

    /**
     * The money threshold as the sender typed it.
     *
     * <p>The argument used to reach the parser through {@code replaceAll("[^0-9.]", "")}, which strips a sign along
     * with every other character: {@code /cleanup 30 -50} ran with a threshold of 50 and deleted every inactive
     * account holding up to 50, the opposite of the filter that was typed, and the run never said so. The currency
     * symbol and the thousands separators are decoration and are still removed; anything else is the sender's mistake
     * and is refused rather than silently re-read.</p>
     *
     * @param arg the threshold as typed
     * @return the threshold the sender asked for
     * @throws TranslatableException when the argument is not a number
     */
    private double parseMoneyArg(final String arg) throws TranslatableException {
        final String undecorated = NumberUtil.sanitizeCurrencyString(arg, ess).replace(",", "");
        try {
            return FloatUtil.parseDouble(undecorated);
        } catch (final NumberFormatException ex) {
            throw new TranslatableException(ex, "invalidNumber");
        }
    }

    /**
     * The homes threshold as the sender typed it.
     *
     * <p>A word where the homes threshold belongs used to fall through to {@code 0}, which kept the sweep's
     * {@code homes <= 0} filter: the run started and the figure the sender typed was dropped with no word about it.
     * It is refused the same way the money threshold already is.</p>
     *
     * @param arg the threshold as typed
     * @return the threshold the sender asked for
     * @throws TranslatableException when the argument is not a number
     */
    private static int parseHomesArg(final String arg) throws TranslatableException {
        if (!NumberUtil.isInt(arg)) {
            throw new TranslatableException("invalidNumber");
        }
        return Integer.parseInt(arg);
    }

    @Override
    protected List<String> tabComplete(CommandSource sender, String commandLabel, String[] args) {
        if (args.length == 1) {
            return DAY_SCALES;
        } else if (args.length == 2 || args.length == 3) {
            return Lists.newArrayList("-1", "0");
        }

        return Collections.emptyList();
    }
}
