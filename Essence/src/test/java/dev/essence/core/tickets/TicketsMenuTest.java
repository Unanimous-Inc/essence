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
package dev.essence.core.tickets;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.gui.MenuHolder;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.InventoryView;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the Tickets screen on {@code /essence menu}: it lists the tickets a staff member may see, opens a ticket's
 * page, and the page's claim and close buttons move the ticket through the queue and write {@code tickets.yml}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TicketsMenuTest {

    private ServerMock server;
    private Essence ess;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        stubMetrics();
    }

    /** A TESTING load skips the metrics wrapper, and every menu open counts through it. */
    private void stubMetrics() {
        final MetricsWrapper metrics = Mockito.mock(MetricsWrapper.class);
        Mockito.when(metrics.getRegistry()).thenReturn(new MetricsRegistry());
        try {
            final Field field = Essence.class.getDeclaredField("metrics");
            field.setAccessible(true);
            field.set(this.ess, metrics);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Essence no longer holds its metrics wrapper in a metrics field", ex);
        }
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetState() {
        Essence.TESTING = true;
        for (final PermissionAttachment attachment : this.attachments) {
            attachment.remove();
        }
        this.attachments.clear();
        for (final PlayerMock player : new ArrayList<>(this.server.getOnlinePlayers())) {
            player.disconnect();
        }
        TestTeardown.settleAsyncWork(this.server);
        new File(this.ess.getDataFolder(), "tickets.yml").delete();
        this.ess.reload();
    }

    @Test
    public void theTicketsScreenClaimsAndClosesTheTicketItLists() {
        final PlayerMock creator = this.server.addPlayer("ticket_screen_creator");
        final PlayerMock staff = this.server.addPlayer("ticket_screen_staff");
        this.ess.getUser(creator);
        this.ess.getUser(staff);
        grant(creator, "essence.ticket", "essence.tickets.create");
        grant(staff, "essence.gui.use", "essence.ticket", "essence.tickets.view", "essence.tickets.claim",
                "essence.tickets.close");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(creator, "ticket create screen case question");
            drain(creator);

            this.ess.getMenus().open(staff, MenuHolder.Type.MAIN, 0);
            this.clickEntry(staff, "tickets");
            final MenuHolder queue = this.holder(staff);
            assertEquals(MenuHolder.Type.TICKETS, queue.getType(), "the tickets entry did not open the queue screen");
            assertTrue(queue.getEntries().contains("1"),
                    "the tickets screen did not list the open ticket: " + queue.getEntries());

            this.clickEntry(staff, "1");
            final MenuHolder detail = this.holder(staff);
            assertEquals(MenuHolder.Type.TICKET_DETAIL, detail.getType(), "clicking a ticket did not open its page");
            assertTrue(detail.getEntries().contains("claim") && detail.getEntries().contains("close"),
                    "the ticket page does not offer claim and close: " + detail.getEntries());

            this.clickEntry(staff, "claim");
            final String claimed = plain(drain(staff));
            assertTrue(claimed.contains("claimed"), "claiming from the ticket page was not confirmed: [" + claimed + "]");
            assertEquals(Tickets.Status.CLAIMED, this.ess.getTickets().get(1).getStatus(),
                    "claiming from the ticket page did not move the ticket to claimed");
            assertEquals("ticket_screen_staff", this.ess.getTickets().get(1).getHandler(),
                    "claiming from the ticket page did not record the staff member");

            this.clickEntry(staff, "close");
            final String closed = plain(drain(staff));
            assertTrue(closed.contains("closed"), "closing from the ticket page was not confirmed: [" + closed + "]");
            assertEquals(Tickets.Status.CLOSED, this.ess.getTickets().get(1).getStatus(),
                    "closing from the ticket page did not move the ticket to closed");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aTicketThatClosedBehindTheQueueIsNotOpened() {
        final PlayerMock creator = this.server.addPlayer("ticket_screen_closed_creator");
        final PlayerMock staff = this.server.addPlayer("ticket_screen_open_only");
        this.ess.getUser(creator);
        this.ess.getUser(staff);
        grant(creator, "essence.ticket", "essence.tickets.create");
        grant(staff, "essence.gui.use", "essence.ticket", "essence.tickets.view.open");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(creator, "ticket create a ticket the queue will lose");
            drain(creator);

            this.ess.getMenus().open(staff, MenuHolder.Type.MAIN, 0);
            this.clickEntry(staff, "tickets");
            final MenuHolder queue = this.holder(staff);
            assertTrue(queue.getEntries().contains("1"),
                    "the tickets screen did not list the open ticket: " + queue.getEntries());

            Essence.TESTING = true;
            this.ess.getTickets().close(1, "console");
            Essence.TESTING = false;

            this.clickEntry(staff, "1");
            final MenuHolder after = this.holder(staff);
            assertEquals(MenuHolder.Type.TICKETS, after.getType(),
                    "clicking a ticket that closed behind the screen opened its page anyway");
            assertFalse(after.getEntries().contains("1"),
                    "the queue still lists a closed ticket the staff member may not see: " + after.getEntries());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aHolderOfOneStatusNodeOpensTheQueue() {
        final PlayerMock creator = this.server.addPlayer("ticket_status_creator");
        final PlayerMock staff = this.server.addPlayer("ticket_status_staff");
        this.ess.getUser(creator);
        this.ess.getUser(staff);
        grant(creator, "essence.ticket", "essence.tickets.create");
        grant(staff, "essence.gui.use", "essence.ticket", "essence.tickets.view.open");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(creator, "ticket create an open ticket for the per-status holder");
            drain(creator);

            this.ess.getMenus().open(staff, MenuHolder.Type.MAIN, 0);
            final MenuHolder main = this.holder(staff);
            assertTrue(main.getEntries().contains("tickets"),
                    "the main menu did not offer tickets to a holder of essence.tickets.view.open: "
                            + main.getEntries());

            this.clickEntry(staff, "tickets");
            final MenuHolder queue = this.holder(staff);
            assertEquals(MenuHolder.Type.TICKETS, queue.getType(),
                    "a holder of essence.tickets.view.open did not open the tickets screen");
            assertTrue(queue.getEntries().contains("1"),
                    "the tickets screen did not list the open ticket: " + queue.getEntries());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aPlayerWithoutTheViewNodeCannotOpenTheTicketsScreen() {
        final PlayerMock plain = this.server.addPlayer("ticket_screen_plain");
        this.ess.getUser(plain);
        grant(plain, "essence.gui.use");

        this.ess.getMenus().open(plain, MenuHolder.Type.MAIN, 0);
        final MenuHolder main = this.holder(plain);
        assertTrue(!main.getEntries().contains("tickets"),
                "the tickets entry was offered to a player without essence.tickets.view: " + main.getEntries());
    }

    private void clickEntry(final PlayerMock player, final String entry) {
        final MenuHolder holder = this.holder(player);
        final int index = holder.getEntries().indexOf(entry);
        assertTrue(index >= 0, "the page does not offer " + entry + ": " + holder.getEntries());
        this.ess.getMenus().handleClick(player, holder, index % MenuHolder.PAGE_SIZE, ClickType.LEFT);
    }

    private MenuHolder holder(final PlayerMock player) {
        final InventoryView view = player.getOpenInventory();
        assertTrue(view != null && view.getTopInventory() != null
                        && view.getTopInventory().getHolder() instanceof MenuHolder,
                "expected an Essence menu for " + player.getName());
        return (MenuHolder) view.getTopInventory().getHolder();
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private static String plain(final String text) {
        return text == null ? "" : text.replaceAll(String.valueOf((char) 0xA7) + ".", "");
    }

    private static String drain(final PlayerMock player) {
        final StringBuilder said = new StringBuilder();
        String next = player.nextMessage();
        while (next != null) {
            if (said.length() > 0) {
                said.append('\n');
            }
            said.append(next);
            next = player.nextMessage();
        }
        return said.toString();
    }
}
