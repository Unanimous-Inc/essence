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
import dev.essence.core.placeholders.PlaceholderSupport;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the tickets module: {@code /ticket create <message>} files a ticket into {@code tickets.yml} and refuses a
 * second one inside the cooldown with the time left; a refused write tells the player nothing was saved; staff claim,
 * reply and close tickets, and a ticket is shown only to staff holding the node of its status;
 * {@code %essence_tickets_open%} counts what still waits; and {@code modules.tickets.enabled: false} refuses the
 * commands and writes nothing.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TicketsModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.shippedConfig = readConfigFile();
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
        clearTicketsFile();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void ticketCreateFilesATicketForStaff() {
        final PlayerMock creator = this.server.addPlayer("ticket_sender");
        final PlayerMock staff = this.server.addPlayer("ticket_staff");
        this.ess.getUser(creator);
        this.ess.getUser(staff);
        grant(creator, "essence.ticket", "essence.tickets.create");
        grant(staff, "essence.ticket", "essence.tickets.view", "essence.tickets.claim");

        Essence.TESTING = false;
        try {
            send(creator, "ticket create my kit vanished after the restart");
            final String said = plain(drain(creator));
            assertTrue(said.contains("opened"),
                    "a filed ticket was not confirmed to the creator: [" + said + "]");
            final String file = readTicketsFile();
            assertTrue(file.contains("message: my kit vanished after the restart"),
                    "the message was not written to tickets.yml: [" + file + "]");
            assertTrue(file.contains("status: open"), "the ticket was not written as open: [" + file + "]");

            send(staff, "ticket list");
            final String listed = plain(drain(staff));
            assertTrue(listed.contains("ticket_sender"),
                    "the staff queue did not list the ticket's creator: [" + listed + "]");
            assertTrue(listed.contains("open"), "the staff queue did not show the ticket as open: [" + listed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSecondTicketInsideTheCooldownIsRefusedWithTheTimeLeft() {
        final PlayerMock creator = this.server.addPlayer("ticket_cd");
        this.ess.getUser(creator);
        grant(creator, "essence.ticket", "essence.tickets.create");

        Essence.TESTING = false;
        try {
            send(creator, "ticket create first question");
            drain(creator);
            send(creator, "ticket create second question");
            final String said = plain(drain(creator));
            assertTrue(said.contains("another ticket in"),
                    "a second ticket inside the cooldown was not refused with the time left: [" + said + "]");
            assertFalse(readTicketsFile().contains("second question"),
                    "the cooldown refusal still wrote the second ticket: [" + readTicketsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteReportsThatNothingWasSaved() throws Exception {
        final PlayerMock creator = this.server.addPlayer("ticket_refused");
        this.ess.getUser(creator);
        grant(creator, "essence.ticket", "essence.tickets.create", "essence.tickets.view");
        clearTicketsFile();
        assertTrue(ticketsFile().mkdirs(), "could not replace tickets.yml with a directory for the case");

        Essence.TESTING = false;
        try {
            send(creator, "ticket create refused message");
            final String said = plain(drain(creator));
            assertTrue(said.contains("not saved"),
                    "a refused write did not tell the player the ticket was not saved: [" + said + "]");
            assertEquals(0, this.ess.getTickets().all().size(),
                    "a refused write still served the ticket in the queue");
            assertEquals("0", PlaceholderSupport.tickets(this.ess, creator, "tickets_open"),
                    "a refused write still counted towards the open tickets");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void staffClaimReplyAndCloseMoveTheTicketThroughTheQueue() {
        final PlayerMock creator = this.server.addPlayer("ticket_flow");
        final PlayerMock staff = this.server.addPlayer("ticket_flow_staff");
        this.ess.getUser(creator);
        this.ess.getUser(staff);
        grant(creator, "essence.ticket", "essence.tickets.create");
        grant(staff, "essence.ticket", "essence.tickets.view", "essence.tickets.claim",
                "essence.tickets.reply", "essence.tickets.close");

        Essence.TESTING = false;
        try {
            send(creator, "ticket create first ticket");
            drain(creator);
            send(staff, "ticket claim 1");
            final String claimed = plain(drain(staff));
            assertTrue(claimed.contains("claimed"), "claiming a ticket was not confirmed: [" + claimed + "]");
            assertTrue(readTicketsFile().contains("handler: ticket_flow_staff"),
                    "the claim did not write the staff member to tickets.yml: [" + readTicketsFile() + "]");

            send(staff, "ticket reply 1 I am looking at the log now");
            final String replied = plain(drain(staff));
            assertTrue(replied.contains("Reply added"), "replying was not confirmed: [" + replied + "]");
            assertTrue(readTicketsFile().contains("I am looking at the log now"),
                    "the reply did not reach tickets.yml: [" + readTicketsFile() + "]");

            send(staff, "ticket close 1");
            final String closed = plain(drain(staff));
            assertTrue(closed.contains("closed"), "closing a ticket was not confirmed: [" + closed + "]");
            assertTrue(readTicketsFile().contains("status: closed"),
                    "closing a ticket did not write its status: [" + readTicketsFile() + "]");

            send(staff, "ticket close 1");
            final String again = plain(drain(staff));
            assertTrue(again.contains("already"), "closing a closed ticket was not refused: [" + again + "]");

            send(staff, "ticket reply 1 one more word");
            final String late = plain(drain(staff));
            assertTrue(late.contains("already"), "replying to a closed ticket was not refused: [" + late + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aTicketIsVisibleOnlyToStaffHoldingTheNodeOfItsStatus() {
        final PlayerMock creator = this.server.addPlayer("ticket_visible");
        final PlayerMock openOnly = this.server.addPlayer("ticket_open_only");
        this.ess.getUser(creator);
        this.ess.getUser(openOnly);
        grant(creator, "essence.ticket", "essence.tickets.create");
        grant(openOnly, "essence.ticket", "essence.tickets.view.open");

        Essence.TESTING = false;
        try {
            send(creator, "ticket create a secret question");
            drain(creator);

            send(openOnly, "ticket info 1");
            final String seen = plain(drain(openOnly));
            assertTrue(seen.contains("a secret question"),
                    "a holder of the open node did not see an open ticket: [" + seen + "]");

            Essence.TESTING = true;
            this.ess.getTickets().close(1, "console");
            Essence.TESTING = false;

            send(openOnly, "ticket info 1");
            final String hidden = plain(drain(openOnly));
            assertTrue(hidden.contains("There is no ticket"),
                    "a closed ticket was answered as anything but a missing one: [" + hidden + "]");
            assertFalse(hidden.contains("a secret question"),
                    "the refusal leaked the message of a ticket the staff member may not see: [" + hidden + "]");

            send(openOnly, "ticket list");
            final String listed = plain(drain(openOnly));
            assertTrue(listed.contains("no tickets to show"),
                    "the queue listed a ticket this staff member may not see: [" + listed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aStaffMemberWithoutTheClaimedNodeCannotActOnAClaimedTicket() {
        final PlayerMock creator = this.server.addPlayer("ticket_act_creator");
        final PlayerMock staff = this.server.addPlayer("ticket_act_staff");
        this.ess.getUser(creator);
        this.ess.getUser(staff);
        grant(creator, "essence.ticket", "essence.tickets.create");
        grant(staff, "essence.ticket", "essence.tickets.view.open", "essence.tickets.claim",
                "essence.tickets.reply", "essence.tickets.close");

        Essence.TESTING = false;
        try {
            send(creator, "ticket create a question another handler claimed");
            drain(creator);
            Essence.TESTING = true;
            this.ess.getTickets().claim(1, "other_staff");
            Essence.TESTING = false;

            send(staff, "ticket claim 1");
            final String claimed = plain(drain(staff));
            assertTrue(claimed.contains("There is no ticket"),
                    "claiming a claimed ticket without the claimed node was not answered like a missing one: ["
                            + claimed + "]");
            assertFalse(claimed.contains("other_staff"),
                    "the refusal named the handler of a ticket the staff member may not see: [" + claimed + "]");

            send(staff, "ticket reply 1 a reply the holder of the open node may not add");
            final String replied = plain(drain(staff));
            assertTrue(replied.contains("There is no ticket"),
                    "a holder of the open node only was allowed to reply to a claimed ticket: [" + replied + "]");

            send(staff, "ticket close 1");
            final String closed = plain(drain(staff));
            assertTrue(closed.contains("There is no ticket"),
                    "a holder of the open node only was allowed to close a claimed ticket: [" + closed + "]");
            assertEquals(Tickets.Status.CLAIMED, this.ess.getTickets().get(1).getStatus(),
                    "a staff member without the claimed node moved the ticket");
            assertFalse(readTicketsFile().contains("a reply the holder of the open node may not add"),
                    "the refused reply still reached tickets.yml: [" + readTicketsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theCompletionOffersOnlyTheTicketsTheSenderMaySee() {
        final PlayerMock first = this.server.addPlayer("ticket_tab_first");
        final PlayerMock second = this.server.addPlayer("ticket_tab_second");
        final PlayerMock openOnly = this.server.addPlayer("ticket_tab_open");
        this.ess.getUser(first);
        this.ess.getUser(second);
        this.ess.getUser(openOnly);
        grant(first, "essence.ticket", "essence.tickets.create");
        grant(second, "essence.ticket", "essence.tickets.create");
        grant(openOnly, "essence.ticket", "essence.tickets.view.open");

        Essence.TESTING = false;
        try {
            send(first, "ticket create the open ticket");
            drain(first);
            send(second, "ticket create the closed ticket");
            drain(second);
            Essence.TESTING = true;
            this.ess.getTickets().close(2, "console");
            Essence.TESTING = false;

            final PluginCommand command = this.server.getPluginCommand("ticket");
            assertNotNull(command, "plugin.yml no longer declares /ticket, so these cases cannot complete it");
            final List<String> offered = this.ess.onTabComplete(openOnly, command, "ticket",
                    new String[] {"info", ""});
            assertNotNull(offered, "/ticket info returned null completions instead of a list");
            assertTrue(offered.contains("1"),
                    "the completion did not offer the open ticket: " + offered);
            assertFalse(offered.contains("2"),
                    "the completion offered the id of a closed ticket to a holder of the open node only: " + offered);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theOpenPlaceholderCountsWhatStillWaits() {
        final PlayerMock creator = this.server.addPlayer("ticket_placeholder");
        this.ess.getUser(creator);
        grant(creator, "essence.ticket", "essence.tickets.create");

        assertEquals("0", PlaceholderSupport.tickets(this.ess, creator, "tickets_open"),
                "an empty queue did not count zero open tickets");
        Essence.TESTING = false;
        try {
            send(creator, "ticket create counted question");
            drain(creator);
            assertEquals("1", PlaceholderSupport.tickets(this.ess, creator, "tickets_open"),
                    "a filed ticket did not count towards %essence_tickets_open%");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandsAndWritesNothing() {
        final PlayerMock creator = this.server.addPlayer("ticket_off");
        this.ess.getUser(creator);
        grant(creator, "essence.ticket", "essence.tickets.create");
        writeModuleEnabled("tickets", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            send(creator, "ticket create off case");
            final String refusal = plain(drain(creator));
            assertTrue(refusal.contains("disabled"),
                    "with the tickets module off /ticket was not refused as disabled: [" + refusal + "]");
            assertEquals(0, this.ess.getTickets().all().size(),
                    "with the tickets module off /ticket still filed a ticket");
            assertFalse(readTicketsFile().contains("off case"),
                    "with the tickets module off /ticket still wrote the ticket into tickets.yml");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aConfigFileReloadAppliesSettingsAndTheModuleSwitch() throws Exception {
        writeConfigValue("tickets.cooldown-seconds", 7);
        writeConfigValue("tickets.max-message-length", 140);
        writeConfigValue("modules.tickets.enabled", false);
        reloadConfigFile();
        assertEquals(7, this.ess.getTickets().cooldownSeconds(),
                "a config.yml reload did not apply tickets.cooldown-seconds");
        assertEquals(140, this.ess.getTickets().maxMessageLength(),
                "a config.yml reload did not apply tickets.max-message-length");
        assertFalse(this.ess.getModules().isEnabled("tickets"),
                "a config.yml reload did not switch the tickets module off");
    }

    private void reloadConfigFile() {
        this.ess.getConfigReload().reload(java.util.Collections.singletonList("config.yml"), results -> { });
        this.server.getScheduler().performTicks(1L);
    }

    private void writeConfigValue(final String path, final Object value) throws IOException {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        config.save(file);
    }

    private void grant(final PlayerMock player, final String... nodes) {
        for (final String node : nodes) {
            this.attachments.add(player.addAttachment(this.ess, node, true));
        }
    }

    private void send(final PlayerMock player, final String command) {
        this.server.dispatchCommand(player, command);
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

    private File ticketsFile() {
        return new File(this.ess.getDataFolder(), "tickets.yml");
    }

    private void clearTicketsFile() {
        final File file = ticketsFile();
        if (file.isDirectory()) {
            final File[] children = file.listFiles();
            if (children != null) {
                for (final File child : children) {
                    child.delete();
                }
            }
        }
        file.delete();
    }

    private String readTicketsFile() {
        try {
            return new String(Files.readAllBytes(ticketsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("tickets.yml was never written", ex);
        }
    }

    private byte[] readConfigFile() {
        try {
            return Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
        }
    }

    private void restoreConfigFile() {
        try {
            Files.write(new File(this.ess.getDataFolder(), "config.yml").toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private void writeModuleEnabled(final String id, final boolean enabled) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules." + id + ".enabled", enabled);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
    }
}
