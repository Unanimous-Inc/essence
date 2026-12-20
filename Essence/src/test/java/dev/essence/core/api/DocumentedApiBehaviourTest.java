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
package dev.essence.core.api;

import dev.essence.api.v2.ChatType;
import dev.essence.api.v2.events.UserMailEvent;
import dev.essence.api.v2.events.chat.GlobalChatEvent;
import dev.essence.api.v2.services.BalanceTop;
import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.core.BalanceTopImpl;
import dev.essence.core.Essence;
import dev.essence.core.MailServiceImpl;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.IllegalFormatException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the behaviour {@code docs/API.md} promises a plugin author, as opposed to the shape
 * {@link PublicApiSurfaceTest} pins.
 *
 * <p>A signature surviving is not a promise kept: {@code sendMail(recipient, sender, text, 0)} could stop
 * meaning "never expires" without any descriptor changing, and a plugin would find out in a user's inbox.
 * Every assertion here corresponds to a sentence on that page, so a change that makes the page untrue
 * fails this class rather than quietly shipping.
 *
 * <p>The plugin is loaded once for the whole class, as in {@link dev.essence.core.MailTest}, because a
 * per-test MockBukkit load costs more memory than a CI worker has.
 */
public class DocumentedApiBehaviourTest {

    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    static void setUp() {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    static void tearDown() {
        // Essence.TESTING has to stay set across the unmock: onDisable skips its provider lookups while
        // it is, and a provider is null once MockBukkit has torn the server down.
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * "Pass 0 for the expiry to send mail that never expires" — the page's words. A message with no expiry
     * must never be reported expired, whatever the clock says, and a message whose expiry has passed must
     * be.
     */
    @Test
    void mailExpiryFollowsTheDocumentedZero() {
        final MailMessage never = new MailMessage(false, false, "Sender", null, System.currentTimeMillis(), 0L, "body");
        assertFalse(never.isExpired(), "expiry 0 means never, but the message reports expired");

        final MailMessage past = new MailMessage(false, false, "Sender", null, System.currentTimeMillis(), System.currentTimeMillis() - 1000L, "body");
        assertTrue(past.isExpired(), "a message whose expiry has passed must report expired");

        final MailMessage future = new MailMessage(false, false, "Sender", null, System.currentTimeMillis(), System.currentTimeMillis() + 60_000L, "body");
        assertFalse(future.isExpired(), "a message an hour from expiry must not report expired");
    }

    /**
     * "The second argument is the {@code MailSender} ... Pass 0 for the expiry" and {@code UserMailEvent}
     * is cancellable — a cancelled delivery must leave the recipient's inbox alone, not add and then remove.
     */
    @Test
    void aCancelledUserMailEventStopsTheDelivery() {
        final PlayerMock player = server.addPlayer("MailRecipient");
        final User user = ess.getUser(player);
        final MailServiceImpl service = new MailServiceImpl(ess);
        final int before = user.getMailMessages().size();

        final Listener cancelAll = new Listener() {
            @EventHandler
            public void onMail(final UserMailEvent event) {
                event.setCancelled(true);
            }
        };
        server.getPluginManager().registerEvents(cancelAll, ess);
        service.sendMail(user, user, "should not arrive", 0L);
        assertEquals(before, user.getMailMessages().size(),
                "a cancelled UserMailEvent still delivered the message; a plugin that filters mail for a muted "
                        + "player would see its filter ignored");
        org.bukkit.event.HandlerList.unregisterAll(cancelAll);

        service.sendMail(user, user, "should arrive", 0L);
        final List<MailMessage> after = user.getMailMessages();
        assertEquals(before + 1, after.size(), "an uncancelled delivery did not reach the inbox");
        assertEquals("should arrive", after.get(0).getMessage(), "the newest mail must be at index 0");
        assertEquals(0L, after.get(0).getTimeExpire(), "sendMail without an expiry stamped one anyway");
    }

    /**
     * "Prefer {@code BigDecimal} throughout — the {@code double} overloads still work but round." Three
     * tenths must be three tenths, and the boundary comparisons on the page must hold at the exact value.
     */
    @Test
    void economyArithmeticIsExact() throws Exception {
        final PlayerMock player = server.addPlayer("ExactBalance");
        final User user = ess.getUser(player);

        dev.essence.core.api.Economy.setMoney(user, new BigDecimal("100"));
        dev.essence.core.api.Economy.add(user, new BigDecimal("0.1"));
        dev.essence.core.api.Economy.add(user, new BigDecimal("0.2"));

        assertEquals(0, new BigDecimal("100.3").compareTo(dev.essence.core.api.Economy.getMoneyExact(user)),
                "100 + 0.1 + 0.2 must be exactly 100.3; a double conversion would leave 100.30000000000001");
        assertTrue(dev.essence.core.api.Economy.hasEnough(user, new BigDecimal("100.3")),
                "hasEnough must be inclusive at the exact balance");
        assertFalse(dev.essence.core.api.Economy.hasEnough(user, new BigDecimal("100.3000001")),
                "hasEnough must be false one ten-millionth above the balance");
        assertFalse(dev.essence.core.api.Economy.hasMore(user, new BigDecimal("100.3")),
                "hasMore must be false at the exact balance");
    }

    /**
     * "The cache is empty until {@code /balancetop} runs or you call {@code calculateBalanceTopMapAsync()},
     * and {@code getCacheAge} returns zero when there has never been a calculation."
     */
    @Test
    void balanceTopStartsEmptyAndUncalculated() {
        final BalanceTop top = new BalanceTopImpl(ess);
        assertTrue(top.getBalanceTopCache().isEmpty(), "a fresh balance top must have an empty cache");
        assertEquals(0L, top.getCacheAge(), "a fresh balance top must report an age of zero");
        assertEquals(0, BigDecimal.ZERO.compareTo(top.getBalanceTopTotal()),
                "a fresh balance top must report a total of zero");
        assertFalse(top.isCacheLocked(), "a fresh balance top must not report a calculation in flight");
        assertThrows(UnsupportedOperationException.class, () -> top.getBalanceTopCache().clear(),
                "the cache is documented as sorted and read-only; handing out a mutable map would let a plugin "
                        + "corrupt the next /balancetop");
    }

    /**
     * "setFormat ... throws {@code IllegalFormatException} for a format with a bad placeholder — build it
     * from a literal rather than from untrusted input." The throw is what makes that warning worth writing,
     * and a plugin that formats a chat line from config relies on it happening before the line is sent.
     */
    @Test
    void chatFormatIsValidatedBeforeItIsStored() {
        final PlayerMock player = server.addPlayer("Chatter");
        final GlobalChatEvent event = new GlobalChatEvent(false, ChatType.SHOUT, player, "&f{0}: {1}",
                "hello", Collections.singleton(player));

        assertEquals("hello", event.getMessage(), "a chat event must expose the message it was built with");
        event.setMessage("changed");
        assertEquals("changed", event.getMessage(), "setMessage must change what getMessage returns");

        assertThrows(IllegalFormatException.class, () -> event.setFormat("%d"),
                "a format whose placeholder cannot accept a player must throw rather than be stored");
        assertEquals("&f{0}: {1}", event.getFormat(),
                "a rejected format must leave the previous one in place; storing it would break the message "
                        + "at delivery time, inside another plugin's listener");

        event.setFormat("%s said %s");
        assertEquals("%s said %s", event.getFormat(), "a valid format must be stored");

        event.setCancelled(true);
        assertTrue(event.isCancelled(), "a cancelled chat event must report cancelled");
    }
}
