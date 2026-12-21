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

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code /skull <owner> <player>} asks {@code essence.skull.others} — "may name a skull owner other than yourself" —
 * of the <em>receiver</em> rather than of the player who typed the command. {@code Commandskull} resolves
 * {@code player} from the second argument, so the node that decides what the first argument means belongs to whoever is
 * being handed the head.
 *
 * <p>Both directions are wrong and both are player-visible: a player with no {@code essence.skull.others} mints any
 * name's head by naming a receiver who holds it, and a staffer who holds it gets their own head whenever the receiver
 * does not. The command's own tab-complete already asks the sender, so the two halves of one command disagree.</p>
 */
public class SkullOthersWrongPartyTest {

    private static final String REQUESTED_OWNER = "ZombieLord";
    private static final String SENDER = "skullWrongPartySender";
    private static final String RECEIVER = "skullWrongPartyTarget";

    private static ServerMock server;
    private static Essence ess;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        server.addSimpleWorld("skullWrongPartyWorld");
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void theSendersNodeDecidesWhichOwnerTheSkullMayName() throws Throwable {
        Essence.TESTING = false;
        try {
            final PlayerMock senderPlayer = server.addPlayer(SENDER);
            final PlayerMock receiverPlayer = server.addPlayer(RECEIVER);
            final User sender = ess.getUser(senderPlayer);
            final User receiver = ess.getUser(receiverPlayer);
            TestTeardown.awaitSettled(server, "the join flows to finish");

            // The receiver holds the node and the sender does not: only the receiver's being uninvolved makes the
            // wrong party visible in what the sender ends up holding.
            receiverPlayer.addAttachment(ess, "essence.skull.others", true);
            senderPlayer.addAttachment(ess, "essence.skull.spawn.others", true);
            assertFalse(sender.isAuthorized("essence.skull.others"),
                    "the fixture gave the sender the node that is supposed to be missing");
            assertTrue(receiver.isAuthorized("essence.skull.others"),
                    "the fixture's receiver does not hold essence.skull.others, so this case could not tell the two "
                            + "parties apart");

            final Commandskull command = new Commandskull();
            command.setEssence(ess);
            command.run(server, sender, "skull", new String[]{REQUESTED_OWNER, RECEIVER});

            TestTeardown.awaitState(server, "the skull to reach " + RECEIVER, () -> headOf(receiverPlayer) != null);

            assertTheHeadNames(receiverPlayer, SENDER,
                    "the gate that decides whether /skull may name another owner asked the receiver, who held "
                            + "essence.skull.others, so a player holding only essence.skull.spawn.others minted "
                            + REQUESTED_OWNER + "'s head and handed it over by naming a receiver who has the node");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSenderWhoHoldsTheNodeNamesAnyOwnerTheyLike() throws Throwable {
        Essence.TESTING = false;
        try {
            final PlayerMock senderPlayer = server.addPlayer("skullHolderSender");
            final PlayerMock receiverPlayer = server.addPlayer("skullPlainReceiver");
            final User sender = ess.getUser(senderPlayer);
            TestTeardown.awaitSettled(server, "the join flows to finish");

            senderPlayer.addAttachment(ess, "essence.skull.others", true);
            senderPlayer.addAttachment(ess, "essence.skull.spawn.others", true);
            assertTrue(sender.isAuthorized("essence.skull.others"), "the fixture did not grant the node it tests for");

            final Commandskull command = new Commandskull();
            command.setEssence(ess);
            command.run(server, sender, "skull", new String[]{REQUESTED_OWNER, "skullPlainReceiver"});

            TestTeardown.awaitState(server, "the skull to reach skullPlainReceiver",
                    () -> headOf(receiverPlayer) != null);

            assertTheHeadNames(receiverPlayer, REQUESTED_OWNER,
                    "this sender holds essence.skull.others and asked for " + REQUESTED_OWNER + ", and a fix that made "
                            + "every skull the sender's own would pass the case above and break the permission it is "
                            + "about");
        } finally {
            Essence.TESTING = true;
        }
    }

    /**
     * Checks the head that reached {@code holder} against the name it must carry, on both facts the stack publishes: the
     * display name the command builds from the owner it resolved, and the owner/profile behind it. There is no message
     * to read in the silent direction - the wrong party hands over the wrong head and says nothing - so the head is the
     * only witness.
     */
    private static void assertTheHeadNames(final PlayerMock holder, final String expected, final String why) {
        final ItemStack head = headOf(holder);
        assertNotNull(head, "no player head reached " + holder.getName() + ", so nothing was handed over at all");
        final SkullMeta meta = (SkullMeta) head.getItemMeta();
        final String displayName = meta.getDisplayName();
        assertNotNull(displayName, "the head the command handed over carries no display name at all");
        assertTrue(displayName.endsWith("Skull of " + expected),
                "the head " + holder.getName() + " was handed reads " + displayName + " rather than " + expected + ": "
                        + why);
        final String owner = meta.getOwningPlayer() == null ? null : meta.getOwningPlayer().getName();
        assertTrue(owner == null || expected.equals(owner),
                "the head's owning player is " + owner + " rather than " + expected + ", whatever its display name "
                        + "says: " + why);
    }

    private static ItemStack headOf(final PlayerMock player) {
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == Material.PLAYER_HEAD) {
                return stack;
            }
        }
        return null;
    }
}
