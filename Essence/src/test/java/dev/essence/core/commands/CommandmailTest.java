/*
 * Essence - a bukkit plugin
 * Copyright (C) 2026 Essence contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package dev.essence.core.commands;

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins what {@code /mail}'s subcommands do to the stored inbox: reading, clearing, the paged listing, and the
 * sender, time and expiry stamped on mail that is sent.
 *
 * <p>{@link dev.essence.core.MailTest} already holds the expiry filter of the two counters and the single-message
 * read, and {@link dev.essence.core.StorageTest} holds one message round-tripping through disk. Nothing here repeats
 * those; what is left is the command itself, which decided all of the above and was otherwise untouched by a test.</p>
 *
 * <p>The rate limit is per sender: a player's UUID and the console each keep their own allowance of
 * {@code mails-per-minute} mail over {@link Commandmail#MAIL_WINDOW_MILLIS}, and a sender's window is dropped once
 * their minute has run out, so neither a busy server-mate nor the map itself grows without bound.</p>
 *
 * <p>The plugin is loaded once for the class, as in {@link dev.essence.core.PayCommandTest}, because a per-test
 * MockBukkit load costs more memory than the CI worker has.</p>
 */
public class CommandmailTest {

    private static final long HOUR = 3_600_000L;

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        // /mail resolves recipients through the user map, which wants a world before it will describe one.
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        // onDisable asks a provider whether the server is stopping unless TESTING short-circuits it.
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /** A runnable that is allowed to throw, so a permission-gated command can be driven from a lambda. */
    private interface MailRun {
        void run() throws Exception;
    }

    private static MailMessage mail(final boolean read, final long expireAt, final String body) {
        return new MailMessage(read, false, "Sender", UUID.randomUUID(), 1_600_000_000_000L, expireAt, body);
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        awaitJoinSettled(user);
        user.cleanup();
        drainMessages(player);
        return user;
    }

    /**
     * A user holding exactly these messages, in this order, already written to disk.
     */
    private static User userWithMail(final String name, final MailMessage... messages) {
        final User user = newUser(name);
        user.setMailList(new ArrayList<>(Arrays.asList(messages)));
        return user;
    }

    /**
     * The join flow ends a paused save transaction on an asynchronous scheduler thread, and its save is a snapshot
     * only the primary thread can take. Mutating the record before that lands would be swallowed by the transaction.
     */
    private static void awaitJoinSettled(final User user) {
        TestTeardown.awaitSettled(server, "the join flow's save of " + user.getName() + " to land at " + userFile(user));
    }

    private static User reloadFromDisk(final User user) {
        final PlayerMock base = (PlayerMock) user.getBase();
        user.cleanup();
        ess.getUsers().invalidate(base.getUniqueId());
        return ess.getUser(base);
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static String readFile(final File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Waits until the user's record on disk carries the text. {@code /mail sendall} runs {@code SendAll} on the
     * scheduler's asynchronous pool, so the effect is not there when the command returns.
     */
    private static void awaitOnDisk(final User user, final String text) {
        final File file = userFile(user);
        TestTeardown.awaitState(server, "Commandmail.SendAll to write '" + text + "' to the record of "
                + user.getName() + " at " + file, () -> {
                    final String current = readFile(file);
                    return current != null && current.contains(text);
                });
    }

    @Test
    public void mailToAPlayerWhoIgnoresTheSenderIsRefusedAndSpendsNoAllowance() throws Exception {
        final User sender = newUser("mailSenderIgnored");
        final User ignoring = newUser("mailRecipientIgnoring");
        final User willing = newUser("mailRecipientWilling");
        ignoring.setIgnoredPlayer(sender, true);
        final PlayerMock senderPlayer = (PlayerMock) sender.getBase();

        withMailLimit(1, () -> {
            asPermitted(senderPlayer, "essence.mail.send", () -> {
                final TranslatableException refused = assertThrows(TranslatableException.class,
                        () -> runMail(sender, "send", ignoring.getName(), "hello"),
                        "/mail send to a player who ignores the sender answered mailSentTo while nothing was "
                                + "delivered: the ignore check wrapped only the delivery");
                assertEquals("tradeIgnored", refused.getTlKey());
            });

            assertTrue(bodies(ignoring).isEmpty(),
                    "the refused mail was delivered anyway: " + bodies(ignoring));

            asPermitted(senderPlayer, "essence.mail.send", () -> runMail(sender, "send", willing.getName(), "hello"));
            assertEquals(1, bodies(willing).size(),
                    "the refused mail spent the sender's per-minute allowance: mails-per-minute is 1 and the next "
                            + "mail to a player who does not ignore the sender was not delivered");
        });
    }

    /**
     * A delivery the recipient's file refuses is refused to the sender, with the reason, and nothing is delivered.
     *
     * <p>{@code User#setMailList} used to hand the write to a queue that only logged a refusal, so this exact case
     * answered {@code mailSentTo} for a mail the next start had never heard of. The store case is
     * {@code MailTest#mailTheFileRefusesIsNotServed}; this one is about what the sender is told.</p>
     */
    @Test
    public void mailTheRecipientsFileRefusesIsAnsweredToTheSender() throws Exception {
        final User sender = newUser("mailSenderRefusedFile");
        final User recipient = newUser("mailRecipientRefusedFile");
        final PlayerMock senderPlayer = (PlayerMock) sender.getBase();

        final File file = userFile(recipient);
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(),
                "the recipient's data file could not be cleared to stand a directory in for it: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
        try {
            asPermitted(senderPlayer, "essence.mail.send", () -> {
                final TranslatableException refused = assertThrows(TranslatableException.class,
                        () -> runMail(sender, "send", recipient.getName(), "hello"),
                        "/mail send answered mailSentTo for a mail the recipient's file refused: the sender was told "
                                + "a message was delivered that does not exist on disk");
                assertEquals("errorWithMessage", refused.getTlKey(),
                        "the sender was refused without being told which write failed");
            });
        } finally {
            assertTrue(file.delete(),
                    "the directory standing in for the recipient's data file could not be removed: " + file);
        }

        assertTrue(bodies(recipient).isEmpty(),
                "the refused mail is served by the recipient's mailbox: " + bodies(recipient));
    }

    /**
     * A delivery the recipient's file refused gives the sender's allowance back. The per-minute window is counted
     * before the mailbox write, so with {@code mails-per-minute} at 1 the refusal spent the one mail the sender had
     * and the retry the refusal itself invited was answered {@code mailDelay}, over a message that never reached a
     * mailbox.
     */
    @Test
    public void aDeliveryTheFileRefusesGivesTheSendersAllowanceBack() throws Exception {
        final User sender = newUser("mailSenderRefund");
        final User recipient = newUser("mailRecipientRefund");
        final PlayerMock senderPlayer = (PlayerMock) sender.getBase();
        final File file = userFile(recipient);

        withMailLimit(1, () -> {
            EssenceConfiguration.flushPendingWrites();
            assertTrue(!file.exists() || file.delete(),
                    "the recipient's data file could not be cleared to stand a directory in for it: " + file);
            assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
            try {
                asPermitted(senderPlayer, "essence.mail.send", () -> {
                    final TranslatableException refused = assertThrows(TranslatableException.class,
                            () -> runMail(sender, "send", recipient.getName(), "refused"),
                            "the fixture expects the recipient's file to refuse this delivery");
                    assertEquals("errorWithMessage", refused.getTlKey(),
                            "the refused delivery was not answered with the write that failed");
                });
            } finally {
                assertTrue(file.delete(),
                        "the directory standing in for the recipient's data file could not be removed: " + file);
                EssenceConfiguration.flushPendingWrites();
            }

            asPermitted(senderPlayer, "essence.mail.send", () -> runMail(sender, "send", recipient.getName(), "delivered"));

            assertEquals(Arrays.asList("delivered"), bodies(recipient),
                    "the sender's only mail of the minute was spent on a delivery the file refused, so the retry it "
                            + "invited was refused with mailDelay and nothing reached the mailbox: a delivery that is "
                            + "refused has to give the allowance back");
        });
    }

    private static List<String> messages(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            messages.add(next);
            next = player.nextMessage();
        }
        return messages;
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever the earlier step queued
        }
    }

    private static int countMentions(final List<String> messages, final String needle) {
        int count = 0;
        for (final String message : messages) {
            if (message.contains(needle)) {
                count++;
            }
        }
        return count;
    }

    private static List<String> bodies(final User user) {
        final List<String> bodies = new ArrayList<>();
        for (final MailMessage message : user.getMailMessages()) {
            bodies.add(message.getMessage());
        }
        return bodies;
    }

    private static Commandmail command() {
        final Commandmail command = new Commandmail();
        command.setEssence(ess);
        return command;
    }

    private static void runMail(final User user, final String... args) throws Exception {
        command().run(server, user, "mail", args);
    }

    /** The read and clear branches walk the player's own mailbox, which needs the module's permissive node. */
    private static void mailAs(final User user, final String... args) throws Exception {
        asPermitted((PlayerMock) user.getBase(), "essence.mail", () -> runMail(user, args));
    }

    private static void consoleMail(final String... args) throws Exception {
        command().run(server, new CommandSource(ess, server.getConsoleSender()), "mail", args);
    }

    /**
     * Runs the body with {@code Essence.TESTING} off and exactly this node granted to the player. TESTING denies
     * every node whatever attachments the mock player holds, so the allowed path has to leave it off; the node is
     * removed again afterwards so no case inherits another's permission.
     */
    private static void asPermitted(final PlayerMock player, final String node, final MailRun body) throws Exception {
        final PermissionAttachment attachment = player.addAttachment(ess, node, true);
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = true;
            attachment.remove();
        }
    }

    /**
     * The same, for a body that sends as two different players: one {@code Essence.TESTING} flip cannot be nested, so
     * both attachments are held for the whole body instead.
     */
    private static void asBothPermitted(final PlayerMock first, final PlayerMock second, final String node,
            final MailRun body) throws Exception {
        final PermissionAttachment firstAttachment = first.addAttachment(ess, node, true);
        final PermissionAttachment secondAttachment = second.addAttachment(ess, node, true);
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = true;
            firstAttachment.remove();
            secondAttachment.remove();
        }
    }

    /**
     * Puts {@code limit} into {@code mails-per-minute} for the body and writes the file back afterwards. The command
     * reads the limit through the settings every other command reads, so the test drives the config rather than a
     * field no production code would look at.
     */
    private static void withMailLimit(final int limit, final MailRun body) throws Exception {
        final File configFile = ess.getSettings().getConfigFile();
        final String original = readFile(configFile);
        if (original == null) {
            fail("the file Settings reads mails-per-minute from does not exist: " + configFile);
        }
        try {
            saveConfig(configFile, original.replaceAll("(?m)^mails-per-minute:.*$", "mails-per-minute: " + limit));
            ess.getSettings().reloadConfig();
            assertEquals(limit, ess.getSettings().getMailsPerMinute(),
                    "the test could not put " + limit + " into mails-per-minute, so the case below would be reading the "
                            + "1000 it ships with and every assertion after it would be about the wrong limit");
            body.run();
        } finally {
            saveConfig(configFile, original);
            ess.getSettings().reloadConfig();
        }
    }

    private static void saveConfig(final File configFile, final String text) throws IOException {
        EssenceConfiguration.flushPendingWrites();
        Files.write(configFile.toPath(), text.getBytes(StandardCharsets.UTF_8));
        EssenceConfiguration.flushPendingWrites();
    }

    /**
     * Fixes the clock the rate windows are measured against for the body, so a minute can be crossed without sleeping
     * through it.
     */
    private static void atTime(final long now, final MailRun body) throws Exception {
        final LongSupplier previous = Commandmail.clock;
        Commandmail.clock = () -> now;
        try {
            body.run();
        } finally {
            Commandmail.clock = previous;
        }
    }

    @Test
    public void readingAnInboxMarksEveryMessageReadAndEmptiesTheUnreadCount() throws Exception {
        final long now = System.currentTimeMillis();
        User user = userWithMail("reader1", mail(false, now + HOUR, "first-mail"), mail(false, now + HOUR, "second-mail"));

        mailAs(user, "read");

        assertEquals(2, user.getMailMessages().size(),
                "/mail read shows the mail, it does not delete live messages; Commandmail drops only entries isExpired "
                        + "reports on");
        for (final MailMessage message : user.getMailMessages()) {
            assertTrue(message.isRead(),
                    "/mail read replaces each shown message with a read copy (iterator.set(new MailMessage(true, ...))); "
                            + "leaving the original unread keeps the counter high after the player has seen it");
        }
        assertEquals(0, user.getUnreadMailAmount(),
                "unread counts entries where !isRead && !isExpired, so once both copies are read the counter must be 0; "
                        + "a counter that only decrements by one turns this red");
        assertEquals(Arrays.asList("first-mail", "second-mail"), bodies(user),
                "reading rewrites the entries in place, so the stored order is the order they were shown in");

        user = reloadFromDisk(user);

        assertEquals(0, user.getUnreadMailAmount(),
                "Commandmail ends the read branch with user.setMailList(mail), which saves; without that call the "
                        + "rewritten flags would only exist in memory and this reload would find them unread");
        assertEquals(2, user.getMailAmount(), "both messages are still live after the reload");
    }

    @Test
    public void readingAndClearingYourOwnMailNeedsTheModuleNode() {
        final User user = userWithMail("node1", mail(false, 0L, "kept"));

        final TranslatableException refusedRead = assertThrows(TranslatableException.class,
                () -> runMail(user, "read"),
                "a player denied essence.mail must not see their mailbox rows");
        assertEquals("noPerm", refusedRead.getTlKey(), "the read refusal is the missing module node");
        assertEquals(1, user.getUnreadMailAmount(),
                "a refused read still marked the mail read");
        final TranslatableException refusedClear = assertThrows(TranslatableException.class,
                () -> runMail(user, "clear"),
                "a player denied essence.mail must not clear their mailbox");
        assertEquals("noPerm", refusedClear.getTlKey(), "the clear refusal is the missing module node");
        assertEquals(Arrays.asList("kept"), bodies(user), "a refused clear emptied the inbox");
    }

    @Test
    public void completionOffersReadAndClearOnlyToHoldersOfTheModuleNode() throws Exception {
        final User user = newUser("node3");
        final PlayerMock player = (PlayerMock) user.getBase();

        final List<String> denied = command().tabComplete(server, user, "mail", null, new String[]{""});
        assertFalse(denied.contains("read"), "a denied player was offered read: " + denied);
        assertFalse(denied.contains("clear"), "a denied player was offered clear: " + denied);

        final PermissionAttachment attachment = player.addAttachment(ess, "essence.mail", true);
        try {
            Essence.TESTING = false;
            final List<String> offered = command().tabComplete(server, user, "mail", null, new String[]{""});
            assertTrue(offered.contains("read") && offered.contains("clear"),
                    "a holder of essence.mail was not offered read and clear: " + offered);
        } finally {
            Essence.TESTING = true;
            attachment.remove();
        }
    }

    @Test
    public void aHolderOfTheModuleNodeReadsTheirOwnMailbox() throws Exception {
        final User user = userWithMail("node2", mail(false, 0L, "seen"));

        mailAs(user, "read");

        assertEquals(Arrays.asList("seen"), bodies(user), "the holder read their mail");
        assertTrue(user.getMailMessages().get(0).isRead(),
                "reading as a holder did not mark the message read");
    }

    @Test
    public void readingShowsNineMessagesPerPageAndTheRestOnTheNextPage() throws Exception {
        final MailMessage[] messages = new MailMessage[10];
        for (int i = 0; i < messages.length; i++) {
            messages[i] = mail(false, 0L, String.format("body%02d", i + 1));
        }
        final User user = userWithMail("reader2", messages);
        final PlayerMock player = (PlayerMock) user.getBase();

        mailAs(user, "read");

        final List<String> firstPage = messages(player);
        assertEquals(9, countMentions(firstPage, "Sender"),
                "SimpleTextPager.showPage renders nine lines per page from start = (page - 1) * 9; showing the whole "
                        + "inbox at once or an off-by-one slice turns this red");
        assertFalse(String.join("\n", firstPage).contains("body10"),
                "the tenth message belongs to page two and must not be on the first page");
        assertEquals(0, user.getUnreadMailAmount(),
                "Commandmail rewrites every entry it walked before the pager renders, so reading page one of ten marks "
                        + "the whole inbox read; marking only the visible page turns this red");

        mailAs(user, "read", "2");

        final List<String> secondPage = messages(player);
        assertEquals(1, countMentions(secondPage, "Sender"),
                "page two holds the one message past the first nine");
        assertTrue(String.join("\n", secondPage).contains("body10"),
                "the second page prints the message the first page left out");
    }

    @Test
    public void readingAnEmptyInboxSaysThereIsNoMailAndChargesNothing() {
        final User user = newUser("reader3");

        assertThrows(NoChargeException.class, () -> mailAs(user, "read"),
                "Commandmail read sends noMail and throws NoChargeException when the inbox is empty; paging an empty "
                        + "inbox instead turns this red");
        assertTrue(String.join("\n", messages((PlayerMock) user.getBase())).contains("You do not have any mail."),
                "the player is told the inbox is empty rather than shown a page of nothing");
    }

    @Test
    public void readingAnInboxOfOnlyExpiredMailPrunesItAndSaysThereIsNoMail() throws Exception {
        final long now = System.currentTimeMillis();
        final User user = userWithMail("expired1",
                mail(false, now - HOUR, "dead-first"), mail(false, now - HOUR, "dead-second"));
        final PlayerMock player = (PlayerMock) user.getBase();

        assertThrows(NoChargeException.class, () -> mailAs(user, "read"),
                "an inbox whose every entry isExpired leaves input.getLines() empty at Commandmail:56, so the read "
                        + "branch answers noMail and throws NoChargeException; charging for it turns this red");
        assertTrue(String.join("\n", messages(player)).contains("You do not have any mail."),
                "the empty page is reported as no mail rather than paged as a page of nothing");
        assertEquals(0, user.getMailMessages().size(),
                "Commandmail:56-59 throws at :58, before the user.setMailList(mail) at :65 that would save the pruned "
                        + "list, so the two entries the iterator removed at :47 only leave this command's local copy; "
                        + "saving the pruned list before the noMail message turns this green");

        final User reloaded = reloadFromDisk(user);
        assertEquals(0, reloaded.getMailMessages().size(),
                "the prune has to reach the stored record: with nothing written back, the next login reloads both "
                        + "expired messages and filters them out again");

        drainMessages(player);
        assertThrows(NoChargeException.class, () -> mailAs(reloaded, "read"),
                "a second read still costs nothing, because the empty inbox is now caught at Commandmail:38-41");
        final List<String> secondRead = messages(player);
        assertTrue(String.join("\n", secondRead).contains("You do not have any mail."),
                "the second read answers from the empty-inbox guard instead of re-filtering the same two entries");
        assertEquals(0, countMentions(secondRead, "Sender"),
                "the expired mail the first read drops at :47 is not shown a second time; a prune that never "
                        + "reaches the store turns this red");
    }

    @Test
    public void readingAMixedInboxKeepsTheLiveMessagesAndDropsTheExpiredOnes() throws Exception {
        final long now = System.currentTimeMillis();
        User user = userWithMail("expired2", mail(false, 0L, "live-first"),
                mail(false, now - HOUR, "dead"), mail(false, now + HOUR, "live-second"));

        mailAs(user, "read");

        assertEquals(Arrays.asList("live-first", "live-second"), bodies(user),
                "Commandmail:47-49 removes only the entry isExpired reports on and leaves the rest in list order; "
                        + "rebuilding the inbox from the pager's lines, or pruning a live message, turns this red");
        assertEquals(0, user.getUnreadMailAmount(),
                "the two survivors are replaced with read copies at :52-53 before the page renders, so neither is "
                        + "left unread once the player has seen it");

        user = reloadFromDisk(user);

        assertEquals(Arrays.asList("live-first", "live-second"), bodies(user),
                "a mixed read ends at :65 user.setMailList(mail), so the pruned and rewritten list is what the next "
                        + "login sees; an expired entry coming back or a live one going missing turns this red");
        assertEquals(2, user.getMailAmount(), "only the two live messages count as mail");
    }

    @Test
    public void readingAFullyLiveInboxDropsNothing() throws Exception {
        final long now = System.currentTimeMillis();
        User user = userWithMail("live1", mail(false, 0L, "first-live"), mail(false, now + HOUR, "second-live"));

        mailAs(user, "read");

        assertEquals(Arrays.asList("first-live", "second-live"), bodies(user),
                "no entry isExpired, so the filter at Commandmail:47-49 removes nothing; a prune that fires on every "
                        + "read turns this red");
        assertEquals(2, user.getMailAmount(), "both messages still count as mail");

        user = reloadFromDisk(user);

        assertEquals(Arrays.asList("first-live", "second-live"), bodies(user),
                "the save at :65 writes the same list it read, so a live inbox survives the reload intact");
        assertEquals(2, user.getMailAmount(), "with nothing expired, nothing is pruned");
    }

    @Test
    public void theBareCommandIsAUsageErrorRatherThanTheInbox() {
        final User user = userWithMail("reader4", mail(false, 0L, "unread-mail"));

        assertThrows(NotEnoughArgumentsException.class, () -> runMail(user),
                "Commandmail.run ends with NotEnoughArgumentsException when no subcommand matched, so bare /mail is the "
                        + "usage line; adding a default that lists the inbox turns this red");
        assertEquals(Arrays.asList("unread-mail"), bodies(user),
                "a refused /mail changes nothing about the stored inbox");
        assertEquals(1, user.getUnreadMailAmount(), "and nothing about the counters");
    }

    @Test
    public void clearingMailEmptiesTheInboxOnDisk() throws Exception {
        final User user = userWithMail("clearer1", mail(false, 0L, "one"), mail(true, 0L, "two"));

        mailAs(user, "clear");

        assertEquals(0, user.getMailMessages().size(),
                "Commandmail clear without a number calls setMailList(null), which the holder reopens as an empty list; "
                        + "clearing a suffix of the list turns this red");
        assertEquals(0, user.getMailAmount(), "nothing is left to count");
        assertEquals(0, user.getUnreadMailAmount(), "nothing is left unread");

        final User reloaded = reloadFromDisk(user);

        assertEquals(0, reloaded.getMailMessages().size(),
                "setMailList saves, so an emptied inbox has to be empty on the next login too; skipping the save "
                        + "leaves the cleared mail on disk");
    }

    @Test
    public void clearingOneIndexKeepsTheRestInOrder() throws Exception {
        User user = userWithMail("clearer2", mail(false, 0L, "first"), mail(false, 0L, "second"), mail(false, 0L, "third"));

        mailAs(user, "clear", "2");

        assertEquals(Arrays.asList("first", "third"), bodies(user),
                "the counted form deletes mails.remove(toRemove - 1), so /mail clear 2 drops the second message and "
                        + "nothing else; a zero-based index or a clear-all turns this red");

        user = reloadFromDisk(user);

        assertEquals(Arrays.asList("first", "third"), bodies(user),
                "the single removal is saved like the clear-all, so the same two survive the reload");
    }

    @Test
    public void clearingAnIndexPastTheEndKeepsEverything() {
        final User user = userWithMail("clearer3", mail(false, 0L, "only"));

        assertThrows(NoChargeException.class, () -> mailAs(user, "clear", "5"),
                "an index above the inbox size sends mailClearIndex and throws NoChargeException before removing "
                        + "anything; clamping to the last message turns this red");
        assertTrue(String.join("\n", messages((PlayerMock) user.getBase())).contains("between 1-"),
                "the refusal names the bounds the player can pick from, so the message is mailClearIndex and not a "
                        + "bare refusal");
        assertEquals(Arrays.asList("only"), bodies(user), "the inbox is untouched");
    }

    @Test
    public void clearingAnotherPlayersMailNeedsThePermission() {
        final User sender = newUser("clearer4");
        final User target = userWithMail("clearer5", mail(false, 0L, "theirs"));

        final TranslatableException failure = assertThrows(TranslatableException.class,
                () -> runMail(sender, "clear", target.getName()),
                "a non-numeric argument is read as another player only when the sender holds "
                        + "essence.mail.clear.others, which TESTING denies; dropping the guard turns this red");
        assertEquals("noPerm", failure.getTlKey(), "the refusal is the missing node");
        assertEquals(Arrays.asList("theirs"), bodies(target), "the other player's mail is untouched");
    }

    @Test
    public void theConsoleClearsAnotherPlayersInbox() throws Exception {
        final User target = userWithMail("clearer6", mail(false, 0L, "theirs"), mail(false, 0L, "also-theirs"));

        consoleMail("clear", target.getName());

        assertEquals(0, target.getMailMessages().size(),
                "the console form resolves the name through getPlayer and then empties that player's list; the guard "
                        + "the player form needs does not apply to the console");
    }

    @Test
    public void sendingMailStampsTheSenderAndKeepsTheNewestFirst() throws Exception {
        final User recipient = newUser("recipient1");
        final User sender = newUser("sender1");
        final PlayerMock senderBase = (PlayerMock) sender.getBase();

        final long before = System.currentTimeMillis();
        asPermitted(senderBase, "essence.mail.send", () -> {
            runMail(sender, "send", recipient.getName(), "first-mail");
            runMail(sender, "send", recipient.getName(), "second-mail");
        });
        final long after = System.currentTimeMillis();

        final List<MailMessage> stored = recipient.getMailMessages();
        assertEquals(2, stored.size(), "both /mail send calls land in the recipient's inbox");
        assertEquals("second-mail", stored.get(0).getMessage(),
                "MailServiceImpl prepends (messages.add(0, message)), so the newest mail is index 0; appending turns "
                        + "this red");
        assertEquals("first-mail", stored.get(1).getMessage(), "the older message slides to index 1");

        final MailMessage newest = stored.get(0);
        assertEquals(sender.getName(), newest.getSenderUsername(),
                "MailServiceImpl takes the sender's name from the MailSender at send time; a null or the recipient's "
                        + "name turns this red");
        assertEquals(sender.getUUID(), newest.getSenderUUID(), "and the sender's UUID with it");
        assertTrue(newest.getTimeSent() >= before && newest.getTimeSent() <= after,
                "the timestamp is System.currentTimeMillis() at send time, so it has to fall between the two samples "
                        + "around the command; a zero or a copied time turns this red");
        assertEquals(0L, newest.getTimeExpire(), "plain /mail send has no expiry, so the zero sentinel stays");
        assertEquals(2, recipient.getUnreadMailAmount(), "both messages arrive unread");

        final User reloaded = reloadFromDisk(recipient);

        assertEquals(Arrays.asList("second-mail", "first-mail"), bodies(reloaded),
                "the list is written in list order, so the newest-first order has to survive the reload, not just "
                        + "the in-memory list");
        assertEquals(sender.getName(), reloaded.getMailMessages().get(0).getSenderUsername(),
                "the sender name is part of the record, not a display-time lookup");
    }

    @Test
    public void consoleMailIsStampedWithTheConsoleSenderAndNoUuid() throws Exception {
        final User recipient = newUser("recipient2");

        consoleMail("send", recipient.getName(), "from-console");

        final User reloaded = reloadFromDisk(recipient);
        assertEquals(1, reloaded.getMailMessages().size(), "the console form sends one message");
        final MailMessage message = reloaded.getMailMessages().get(0);
        assertEquals("Console", message.getSenderUsername(),
                "the console path sends as Console.getInstance(), whose name is the literal Console");
        assertNull(message.getSenderUUID(),
                "MailMessageSerializer writes a null sender UUID as the string 'null' and reads it back as null; "
                        + "parsing it as a UUID or dropping the field turns this red");
        assertEquals("from-console", message.getMessage(), "the body is stored as typed");
        assertEquals(1, reloaded.getUnreadMailAmount(), "console mail arrives unread like any other");
    }

    @Test
    public void aMutedPlayerCannotSendMail() throws Exception {
        final User recipient = newUser("recipient3");
        final User sender = newUser("sender3");
        sender.setMuted(true);

        final TranslatableException failure = assertThrows(TranslatableException.class,
                () -> asPermitted((PlayerMock) sender.getBase(), "essence.mail.send",
                        () -> runMail(sender, "send", recipient.getName(), "silenced-mail")),
                "Commandmail refuses a muted sender before it resolves the recipient; dropping the isMuted guard lets "
                        + "a silenced player keep mailing people directly");
        assertEquals("voiceSilenced", failure.getTlKey(),
                "with no mute reason and no timeout the refusal is the plain voiceSilenced line");
        assertEquals(0, recipient.getMailMessages().size(), "the refused mail is never delivered");
    }

    @Test
    public void aMessageOverTheLimitIsRefused() throws Exception {
        final User recipient = newUser("recipient4");
        final User sender = newUser("sender4");
        final StringBuilder longBody = new StringBuilder();
        for (int i = 0; i < 1001; i++) {
            longBody.append('a');
        }

        final TranslatableException failure = assertThrows(TranslatableException.class,
                () -> asPermitted((PlayerMock) sender.getBase(), "essence.mail.send",
                        () -> runMail(sender, "send", recipient.getName(), longBody.toString())),
                "Commandmail measures the formatted message against the 1000-character cap and refuses with "
                        + "mailTooLong; removing the cap turns this red");
        assertEquals("mailTooLong", failure.getTlKey(), "the refusal names the length");
        assertEquals(0, recipient.getMailMessages().size(), "an overlong mail is never stored");
    }

    @Test
    public void twoSendersEachGetTheirOwnAllowanceInTheSameMinute() throws Exception {
        final User recipient = newUser("limiter1");
        final User first = newUser("limiter2");
        final User second = newUser("limiter3");
        final long now = System.currentTimeMillis();

        withMailLimit(2, () -> atTime(now,
                () -> asBothPermitted((PlayerMock) first.getBase(), (PlayerMock) second.getBase(), "essence.mail.send",
                        () -> {
                            runMail(first, "send", recipient.getName(), "first-1");
                            runMail(first, "send", recipient.getName(), "first-2");
                            runMail(second, "send", recipient.getName(), "second-1");
                            runMail(second, "send", recipient.getName(), "second-2");

                            final TranslatableException refusal = assertThrows(TranslatableException.class,
                                    () -> runMail(first, "send", recipient.getName(), "first-3"),
                                    "Commandmail:129 charges a mail to the window keyed by user.getUUID() in the map at "
                                            + "Commandmail:46, and Commandmail:340 refuses the third for that one sender; "
                                            + "one counter shared by the server, the way the old static pair shared it, "
                                            + "counts the other sender's two mails against this one and lets this "
                                            + "send through");
                            assertEquals("mailRateLimited", refusal.getTlKey(),
                                    "the over-limit send is refused by the rate limit at Commandmail:130");
                            assertTrue(refusal.getArgs()[0].toString().matches("\\d+[dhms].*"),
                                    "the refusal names how long is left in the shared duration shape: "
                                            + refusal.getArgs()[0]);
                            assertEquals(2, ((Number) refusal.getArgs()[1]).intValue(),
                                    "the refusal quotes the configured mails-per-minute it enforced");
                        })));

        assertEquals(Arrays.asList("second-2", "second-1", "first-2", "first-1"), bodies(recipient),
                "each sender's own allowance of two lets both of them through in the same minute, and the refused third "
                        + "mail from the first sender never arrives");
    }

    @Test
    public void theRefusalLiftsOnceTheSendersMinuteHasRunOut() throws Exception {
        final User recipient = newUser("limiter4");
        final User sender = newUser("limiter5");
        // Far enough ahead that the sweep below sees this case's windows and nothing an earlier case left behind.
        final long start = System.currentTimeMillis() + 5 * Commandmail.MAIL_WINDOW_MILLIS;

        withMailLimit(1, () -> {
            atTime(start, () -> asPermitted((PlayerMock) sender.getBase(), "essence.mail.send", () -> {
                runMail(sender, "send", recipient.getName(), "inside-the-minute");
                final TranslatableException refusal = assertThrows(TranslatableException.class,
                        () -> runMail(sender, "send", recipient.getName(), "still-inside-the-minute"),
                        "Commandmail:340 counts the second mail against the window at Commandmail:46 and compares it "
                                + "with the limit, so with mails-per-minute at 1 the second send inside the same minute "
                                + "is refused; a window that does not count a send, or one compared with >= instead of "
                                + ">, lets it through");
                assertEquals("mailRateLimited", refusal.getTlKey(), "the refusal is the rate limit, not another guard");
            }));
            atTime(start + Commandmail.MAIL_WINDOW_MILLIS + 1L,
                    () -> asPermitted((PlayerMock) sender.getBase(), "essence.mail.send", () -> {
                        runMail(sender, "send", recipient.getName(), "after-the-minute");
                    }));
        });

        assertEquals(Arrays.asList("after-the-minute", "inside-the-minute"), bodies(recipient),
                "Commandmail:345 drops a window once more than MAIL_WINDOW_MILLIS of Commandmail:34 has passed since it "
                        + "opened, so the same sender's next mail starts a fresh one and is delivered; a window that "
                        + "never expires keeps the sender refused for the rest of the server's life");
        assertEquals(1, Commandmail.trackedSenders(),
                "the map at Commandmail:46 keeps only the senders whose minute is still running, so after the sweep one "
                        + "entry is left for this sender and every other sender's window with it; keeping a window per "
                        + "sender that ever mailed grows the map without bound");
    }

    @Test
    public void theConsoleHasAnAllowanceOfItsOwnRatherThanAPlayers() throws Exception {
        final User recipient = newUser("limiter6");
        final User sender = newUser("limiter7");
        final long now = System.currentTimeMillis();

        withMailLimit(1, () -> atTime(now, () -> asPermitted((PlayerMock) sender.getBase(), "essence.mail.send",
                () -> {
                    runMail(sender, "send", recipient.getName(), "from-the-player");
                    consoleMail("send", recipient.getName(), "from-the-console");

                    final TranslatableException playerRefusal = assertThrows(TranslatableException.class,
                            () -> runMail(sender, "send", recipient.getName(), "from-the-player-again"),
                            "Commandmail:129 is past its allowance with mails-per-minute at 1, so the console's mail "
                                    + "cannot have been counted against it: one window shared by every sender lets the "
                                    + "console's send push the player over here instead of on their own second mail");
                    assertEquals("mailRateLimited", playerRefusal.getTlKey(),
                            "the player is refused by the rate limit at Commandmail:130");

                    final TranslatableException consoleRefusal = assertThrows(TranslatableException.class,
                            () -> consoleMail("send", recipient.getName(), "from-the-console-again"),
                            "Commandmail:286 counts the console as the single sender at Commandmail:39, so its second "
                                    + "mail in the minute is refused as well; exempting the console from the limit, or "
                                    + "letting it spend a player's allowance, turns this red");
                    assertEquals("mailRateLimited", consoleRefusal.getTlKey(),
                            "the console's refusal is the same rate limit the player form uses");
                })));

        assertEquals(Arrays.asList("from-the-console", "from-the-player"), bodies(recipient),
                "the second mail of each sender is refused, so the inbox holds exactly the first from each of them");
    }

    @Test
    public void sendtempStampsAnAbsoluteExpiryThatSurvivesTheReload() throws Exception {
        final User recipient = newUser("recipient5");
        final User sender = newUser("sender5");

        final long before = System.currentTimeMillis();
        asPermitted((PlayerMock) sender.getBase(), "essence.mail.sendtemp",
                () -> runMail(sender, "sendtemp", recipient.getName(), "1h", "timed-mail"));
        final long after = System.currentTimeMillis();

        User reloaded = reloadFromDisk(recipient);
        final List<MailMessage> stored = reloaded.getMailMessages();
        assertEquals(1, stored.size(), "the timed mail is stored like any other");
        final MailMessage timed = stored.get(0);
        assertEquals("timed-mail", timed.getMessage(), "the body is the fourth argument, not the duration");
        assertTrue(timed.getTimeExpire() >= before + HOUR && timed.getTimeExpire() <= after + HOUR,
                "MailMessage.isExpired compares the expire field against the current epoch, so /mail sendtemp has to "
                        + "store parseDateDiff's absolute instant (now + 1h); storing the duration itself leaves an "
                        + "epoch-1970 expiry and the mail is expired on arrival");
        assertFalse(timed.isExpired(), "an hour out is still live");
        assertEquals(1, reloaded.getMailAmount(), "and it counts towards the total");
        assertEquals(1, reloaded.getUnreadMailAmount(), "as unread mail");

        reloaded = reloadFromDisk(reloaded);

        assertEquals(timed.getTimeExpire(), reloaded.getMailMessages().get(0).getTimeExpire(),
                "MailMessageSerializer writes and reads the expire field, so the instant has to survive the reload; "
                        + "dropping it turns a live timed mail into a permanent one");
    }

    @Test
    public void sendtempRejectsADurationItCannotParse() throws Exception {
        final User recipient = newUser("recipient6");
        final User sender = newUser("sender6");

        final TranslatableException failure = assertThrows(TranslatableException.class,
                () -> asPermitted((PlayerMock) sender.getBase(), "essence.mail.sendtemp",
                        () -> runMail(sender, "sendtemp", recipient.getName(), "1x", "timed-mail")),
                "DateUtil.parseDateDiff raises illegalDate for an unreadable duration before the mail is built; "
                        + "accepting the argument turns this red");
        assertEquals("illegalDate", failure.getTlKey(), "the refusal points at the duration argument");
        assertEquals(0, recipient.getMailMessages().size(), "a mail whose expiry cannot be read is never sent");
    }

    @Test
    public void sendallDeliversToEveryStoredUser() throws Exception {
        final User first = newUser("broadcast1");
        final User second = newUser("broadcast2");

        consoleMail("sendall", "broadcast-mail");

        awaitOnDisk(first, "broadcast-mail");
        awaitOnDisk(second, "broadcast-mail");

        final User firstReloaded = reloadFromDisk(first);
        final User secondReloaded = reloadFromDisk(second);
        assertEquals(1, firstReloaded.getMailMessages().size(), "sendall writes one message per stored user");
        assertEquals(1, secondReloaded.getMailMessages().size(),
                "Commandmail.SendAll walks every UUID the user map knows, so nobody is skipped");
        assertEquals("broadcast-mail", firstReloaded.getMailMessages().get(0).getMessage(), "with the typed body");
        assertEquals("Console", firstReloaded.getMailMessages().get(0).getSenderUsername(),
                "the console form of sendall sends as the console");
    }
}
