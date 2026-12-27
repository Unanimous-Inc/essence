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
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins mail attachments: an item in hand or a money amount travels with the mail and is claimed back, while a
 * refused mailbox write leaves what the sender attached with the sender and a full inventory refuses the claim.
 */
public class MailAttachmentTest {

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("mailAttach");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    private interface MailRun {
        void run() throws Exception;
    }

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        TestTeardown.awaitSettled(server, "the join flow's save of " + user.getName() + " to land at " + userFile(user));
        user.cleanup();
        while (player.nextMessage() != null) {
            // discard messages queued by the join
        }
        return user;
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static void runMail(final User user, final String... args) throws Exception {
        final Commandmail command = new Commandmail();
        command.setEssence(ess);
        command.run(server, user, "mail", args);
    }

    private static void asPermitted(final PlayerMock player, final String[] nodes, final MailRun body) throws Exception {
        final PermissionAttachment[] attachments = new PermissionAttachment[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            attachments[i] = player.addAttachment(ess, nodes[i], true);
        }
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = true;
            for (final PermissionAttachment attachment : attachments) {
                attachment.remove();
            }
        }
    }

    private static String[] sendNodes(final String attachNode) {
        return new String[] {"essence.mail.send", attachNode};
    }

    private static void flushWrites() {
        EssenceConfiguration.flushPendingWrites();
    }

    private static void replaceWithDirectory(final File file) {
        flushWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    private static void restoreFile(final File file) {
        if (file.isDirectory()) {
            assertTrue(file.delete(), "the directory standing in for the file could not be removed: " + file);
        }
    }

    @Test
    public void itemInHandTravelsWithMailShowsInInboxAndClaimsToTheRecipient() throws Exception {
        final User sender = newUser("attachItemSender");
        final User recipient = newUser("attachItemRecipient");
        final PlayerMock senderPlayer = (PlayerMock) sender.getBase();
        final PlayerMock recipientPlayer = (PlayerMock) recipient.getBase();
        final ItemStack gift = new ItemStack(Material.DIAMOND, 1);
        senderPlayer.getInventory().setItemInMainHand(gift);

        asPermitted(senderPlayer, sendNodes("essence.mail.attach.item"),
                () -> runMail(sender, "send", recipient.getName(), "take this", "-item"));

        final List<MailMessage> received = recipient.getMailMessages();
        assertEquals(1, received.size(),
                "the item-attached mail was not delivered: /mail send must store the message with the item attached");
        final String line = ess.getMail().getMailLine(received.get(0));
        assertTrue(line.contains("Diamond"),
                "the inbox line does not show the attached item: " + line);
        assertEquals(Material.AIR, senderPlayer.getInventory().getItemInMainHand().getType(),
                "the attached item was never taken from the sender's hand");

        asPermitted(recipientPlayer, new String[] {"essence.mail.claim"}, () -> runMail(recipient, "claim"));

        assertTrue(recipientPlayer.getInventory().containsAtLeast(new ItemStack(Material.DIAMOND, 1), 1),
                "the claim did not place the attached diamond into the recipient's inventory");
        asPermitted(recipientPlayer, new String[] {"essence.mail.claim"}, () -> runMail(recipient, "claim"));
        assertEquals(1, countDiamonds(recipientPlayer),
                "a second claim delivered the item again instead of removing the attachment on the first claim");
    }

    @Test
    public void moneyAttachmentLeavesTheSenderAndPaysTheRecipientOnClaim() throws Exception {
        final User sender = newUser("attachMoneySender");
        final User recipient = newUser("attachMoneyRecipient");
        final PlayerMock senderPlayer = (PlayerMock) sender.getBase();
        final PlayerMock recipientPlayer = (PlayerMock) recipient.getBase();
        sender.setMoney(new BigDecimal("100"));

        asPermitted(senderPlayer, sendNodes("essence.mail.attach.money"),
                () -> runMail(sender, "send", recipient.getName(), "for you", "-money", "40"));

        final List<MailMessage> received = recipient.getMailMessages();
        assertEquals(1, received.size(),
                "the money-attached mail was not delivered: /mail send must store the message with the amount attached");
        final String line = ess.getMail().getMailLine(received.get(0));
        assertTrue(line.contains("40"), "the inbox line does not show the attached money amount: " + line);
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("60")),
                "the attached money was never taken from the sender: " + sender.getMoney());

        asPermitted(recipientPlayer, new String[] {"essence.mail.claim"}, () -> runMail(recipient, "claim"));

        assertEquals(0, recipient.getMoney().compareTo(new BigDecimal("40")),
                "the claim did not pay the attached amount into the recipient's balance: " + recipient.getMoney());
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("60")),
                "the claim changed the sender's balance a second time: " + sender.getMoney());
    }

    @Test
    public void aRefusedMailboxWriteKeepsTheItemAndMoneyWithTheSender() throws Exception {
        final User sender = newUser("attachRefusedSender");
        final User itemRecipient = newUser("attachRefusedItem");
        final User moneyRecipient = newUser("attachRefusedMoney");
        final PlayerMock senderPlayer = (PlayerMock) sender.getBase();
        final ItemStack gift = new ItemStack(Material.DIAMOND, 1);
        senderPlayer.getInventory().setItemInMainHand(gift);
        sender.setMoney(new BigDecimal("100"));

        final File itemFile = userFile(itemRecipient);
        replaceWithDirectory(itemFile);
        try {
            final TranslatableException itemRefused = assertThrows(TranslatableException.class,
                    () -> asPermitted(senderPlayer, sendNodes("essence.mail.attach.item"),
                            () -> runMail(sender, "send", itemRecipient.getName(), "lost item", "-item")));
            assertEquals("errorWithMessage", itemRefused.getTlKey(),
                    "the refused mailbox write must still answer the sender with the refusal: " + itemRefused.getTlKey());
        } finally {
            restoreFile(itemFile);
        }
        assertEquals(Material.DIAMOND, senderPlayer.getInventory().getItemInMainHand().getType(),
                "the attached item left the sender's hand although the recipient's mailbox refused the write");

        final File moneyFile = userFile(moneyRecipient);
        replaceWithDirectory(moneyFile);
        try {
            assertThrows(TranslatableException.class,
                    () -> asPermitted(senderPlayer, sendNodes("essence.mail.attach.money"),
                            () -> runMail(sender, "send", moneyRecipient.getName(), "lost money", "-money", "40")));
        } finally {
            restoreFile(moneyFile);
        }
        assertEquals(0, sender.getMoney().compareTo(new BigDecimal("100")),
                "the attached money left the sender's balance although the recipient's mailbox refused the write");
    }

    @Test
    public void aFullInventoryRefusesTheClaimAndKeepsTheAttachmentInTheMailbox() throws Exception {
        final User sender = newUser("attachFullSender");
        final User recipient = newUser("attachFullRecipient");
        final PlayerMock senderPlayer = (PlayerMock) sender.getBase();
        final PlayerMock recipientPlayer = (PlayerMock) recipient.getBase();
        senderPlayer.getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND, 1));

        for (int slot = 0; slot < recipientPlayer.getInventory().getStorageContents().length; slot++) {
            recipientPlayer.getInventory().setItem(slot, new ItemStack(Material.STONE, 64));
        }

        asPermitted(senderPlayer, sendNodes("essence.mail.attach.item"),
                () -> runMail(sender, "send", recipient.getName(), "no room", "-item"));

        asPermitted(recipientPlayer, new String[] {"essence.mail.claim"}, () -> {
            final TranslatableException refused = assertThrows(TranslatableException.class,
                    () -> runMail(recipient, "claim"),
                    "a full inventory must refuse the claim rather than dropping the item on the floor");
            assertEquals("mailClaimInventoryFull", refused.getTlKey(),
                    "the refusal names the full inventory: " + refused.getTlKey());
        });
        assertEquals(0, countDiamonds(recipientPlayer), "the refused claim still placed the item in the full inventory");

        recipientPlayer.getInventory().setItem(0, null);
        asPermitted(recipientPlayer, new String[] {"essence.mail.claim"}, () -> runMail(recipient, "claim"));
        assertEquals(1, countDiamonds(recipientPlayer),
                "the attachment was lost from the mailbox when the full inventory refused the first claim");
    }

    private static int countDiamonds(final PlayerMock player) {
        int count = 0;
        for (final ItemStack stack : Arrays.asList(player.getInventory().getContents())) {
            if (stack != null && stack.getType() == Material.DIAMOND) {
                count += stack.getAmount();
            }
        }
        return count;
    }
}
