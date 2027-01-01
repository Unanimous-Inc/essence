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
package dev.essence.core.visibility;

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.commands.EssenceCommand;
import dev.essence.core.tickets.Tickets;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compares the tab completion of the command families PR #904 did not cover - kits, jail, warps, homes, holograms,
 * NPCs, spawners, tickets, mail and reports - against the permission node each sub-command's own run checks: a word
 * whose run answers noPerm for a viewer must not be offered to that viewer, and a word the viewer's node admits must
 * not be hidden.
 *
 * <p>The brief also named mob stack and guilds: the tree has no {@code /mobstack} or guild command (mob stacking is
 * configured through {@code mobstack} and driven by {@code /spawner}), so those two families have no completion to
 * audit.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CompletionGateParityTest {

    private ServerMock server;
    private Essence ess;
    private World world;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        this.world = this.server.addSimpleWorld("gateworld");
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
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
    }

    @Test
    public void warpsAdminActionsFollowTheAdminNode() throws Exception {
        this.ess.getWarps().setWarp("gate_hub", new Location(this.world, 1.5D, 64.0D, 1.5D));
        final PlayerMock visitor = addPlayer("gate_warps_visitor", "essence.warps");
        final PlayerMock admin = addPlayer("gate_warps_admin", "essence.warps", "essence.warps.admin");

        Essence.TESTING = false;
        try {
            final List<String> visitorOffer = completions(visitor, "warps", "");
            assertTrue(visitorOffer.contains("list"),
                    "tab completion hid the open /warps list from a holder of essence.warps: " + visitorOffer);
            assertFalse(visitorOffer.contains("category"),
                    "tab completion offered /warps category without essence.warps.admin: " + visitorOffer);
            assertFalse(visitorOffer.contains("reload"),
                    "tab completion offered /warps reload without essence.warps.admin: " + visitorOffer);
            assertFalse(visitorOffer.contains("sign"),
                    "tab completion offered /warps sign without essence.warps.admin: " + visitorOffer);

            final List<String> adminOffer = completions(admin, "warps", "");
            assertTrue(adminOffer.contains("category"),
                    "tab completion hid /warps category from a holder of essence.warps.admin: " + adminOffer);
            assertTrue(adminOffer.contains("reload"),
                    "tab completion hid /warps reload from a holder of essence.warps.admin: " + adminOffer);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void ticketSubcommandsFollowTheirNodes() {
        final PlayerMock reporter = addPlayer("gate_ticket_reporter");
        final PlayerMock staff = addPlayer("gate_ticket_staff", "essence.ticket", "essence.tickets.view",
                "essence.tickets.claim");
        final PlayerMock closer = addPlayer("gate_ticket_closer", "essence.ticket", "essence.tickets.view",
                "essence.tickets.close");
        final Tickets.Ticket ticket = this.ess.getTickets().submit(reporter.getUniqueId(), reporter.getName(),
                "help me");
        final String id = String.valueOf(ticket.getId());

        Essence.TESTING = false;
        try {
            final List<String> reporterOffer = completions(reporter, "ticket", "");
            assertTrue(reporterOffer.contains("create"),
                    "tab completion hid /ticket create from a holder of essence.tickets.create: " + reporterOffer);
            assertTrue(reporterOffer.contains("info"),
                    "tab completion hid /ticket info from a ticket's creator without a view node: " + reporterOffer);
            assertFalse(reporterOffer.contains("claim"),
                    "tab completion offered /ticket claim without essence.tickets.claim: " + reporterOffer);
            assertFalse(reporterOffer.contains("close"),
                    "tab completion offered /ticket close without essence.tickets.close: " + reporterOffer);
            assertFalse(reporterOffer.contains("list"),
                    "tab completion offered /ticket list without a ticket view node: " + reporterOffer);
            assertTrue(completions(reporter, "ticket", "info", "").contains(id),
                    "tab completion hid the creator's own ticket id on /ticket info: "
                            + completions(reporter, "ticket", "info", ""));

            final List<String> staffOffer = completions(staff, "ticket", "");
            assertTrue(staffOffer.contains("list"),
                    "tab completion hid /ticket list from a holder of essence.tickets.view: " + staffOffer);
            assertTrue(staffOffer.contains("claim"),
                    "tab completion hid /ticket claim from a holder of essence.tickets.claim: " + staffOffer);
            assertFalse(staffOffer.contains("close"),
                    "tab completion offered /ticket close without essence.tickets.close: " + staffOffer);

            final List<String> managerOffer = completions(closer, "ticket", "");
            assertTrue(managerOffer.contains("close"),
                    "tab completion hid /ticket close from a holder of essence.tickets.close: " + managerOffer);
            assertFalse(managerOffer.contains("claim"),
                    "tab completion offered /ticket claim to a holder without essence.tickets.claim: " + managerOffer);

            assertFalse(completions(reporter, "ticket", "claim", "").contains(id),
                    "tab completion offered a ticket id on /ticket claim to a viewer without the claim node");
            assertFalse(completions(staff, "ticket", "close", "").contains(id),
                    "tab completion offered a ticket id on /ticket close to a viewer without the close node");
            assertTrue(completions(staff, "ticket", "claim", "").contains(id),
                    "tab completion hid the ticket id on /ticket claim from a holder of its node");
            assertTrue(completions(closer, "ticket", "close", "").contains(id),
                    "tab completion hid the ticket id on /ticket close from a holder of its node");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void hologramAdminActionsFollowTheAdminNode() {
        this.ess.getHolograms().reloadConfig();
        this.ess.getHolograms().create("gate_holo", this.world.getSpawnLocation(), "&eLine one", "");
        final PlayerMock viewer = addPlayer("gate_holo_viewer", "essence.hologram");
        final PlayerMock admin = addPlayer("gate_holo_admin", "essence.hologram", "essence.hologram.admin");

        Essence.TESTING = false;
        try {
            final List<String> viewerOffer = completions(viewer, "hologram", "");
            assertTrue(viewerOffer.contains("list"),
                    "tab completion hid /hologram list from a holder of essence.hologram: " + viewerOffer);
            assertFalse(viewerOffer.contains("create"),
                    "tab completion offered /hologram create without essence.hologram.admin: " + viewerOffer);
            assertFalse(viewerOffer.contains("delete"),
                    "tab completion offered /hologram delete without essence.hologram.admin: " + viewerOffer);
            assertFalse(viewerOffer.contains("reload"),
                    "tab completion offered /hologram reload without essence.hologram.admin: " + viewerOffer);

            final List<String> adminOffer = completions(admin, "hologram", "");
            assertTrue(adminOffer.contains("delete"),
                    "tab completion hid /hologram delete from a holder of essence.hologram.admin: " + adminOffer);
            assertTrue(adminOffer.contains("reload"),
                    "tab completion hid /hologram reload from a holder of essence.hologram.admin: " + adminOffer);

            assertFalse(completions(viewer, "hologram", "delete", "").contains("gate_holo"),
                    "tab completion offered hologram ids on /hologram delete without essence.hologram.admin");
            assertTrue(completions(viewer, "hologram", "info", "").contains("gate_holo"),
                    "tab completion hid hologram ids on the open /hologram info from a holder of essence.hologram");
            assertTrue(completions(admin, "hologram", "delete", "").contains("gate_holo"),
                    "tab completion hid hologram ids on /hologram delete from a holder of essence.hologram.admin");
            assertFalse(completions(viewer, "hologram", "setline", "gate_holo", "").contains("1"),
                    "tab completion offered line numbers on /hologram setline without essence.hologram.admin");
            assertTrue(completions(admin, "hologram", "setline", "gate_holo", "").contains("1"),
                    "tab completion hid line numbers on /hologram setline from a holder of essence.hologram.admin");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void npcAdminActionsFollowTheAdminNode() {
        this.ess.getNpcs().reloadConfig();
        this.ess.getNpcs().create("gate_npc", this.world.getSpawnLocation(), "&eGuide");
        final PlayerMock viewer = addPlayer("gate_npc_viewer", "essence.npc");
        final PlayerMock admin = addPlayer("gate_npc_admin", "essence.npc", "essence.npc.admin");

        Essence.TESTING = false;
        try {
            final List<String> viewerOffer = completions(viewer, "npc", "");
            assertTrue(viewerOffer.contains("list"),
                    "tab completion hid /npc list from a holder of essence.npc: " + viewerOffer);
            assertFalse(viewerOffer.contains("create"),
                    "tab completion offered /npc create without essence.npc.admin: " + viewerOffer);
            assertFalse(viewerOffer.contains("delete"),
                    "tab completion offered /npc delete without essence.npc.admin: " + viewerOffer);
            assertFalse(viewerOffer.contains("reload"),
                    "tab completion offered /npc reload without essence.npc.admin: " + viewerOffer);

            final List<String> adminOffer = completions(admin, "npc", "");
            assertTrue(adminOffer.contains("delete"),
                    "tab completion hid /npc delete from a holder of essence.npc.admin: " + adminOffer);
            assertTrue(adminOffer.contains("reload"),
                    "tab completion hid /npc reload from a holder of essence.npc.admin: " + adminOffer);

            assertFalse(completions(viewer, "npc", "delete", "").contains("gate_npc"),
                    "tab completion offered NPC ids on /npc delete without essence.npc.admin");
            assertTrue(completions(viewer, "npc", "info", "").contains("gate_npc"),
                    "tab completion hid NPC ids on the open /npc info from a holder of essence.npc");
            assertTrue(completions(admin, "npc", "delete", "").contains("gate_npc"),
                    "tab completion hid NPC ids on /npc delete from a holder of essence.npc.admin");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void spawnerSubcommandsFollowTheirNodes() {
        final PlayerMock mobHolder = addPlayer("gate_spawner_zombie", "essence.spawner", "essence.spawner.zombie");
        deny(mobHolder, "essence.spawner.upgrade");
        final PlayerMock upgradeHolder = addPlayer("gate_spawner_upgrade", "essence.spawner",
                "essence.spawner.upgrade");
        final PlayerMock admin = addPlayer("gate_spawner_admin", "essence.spawner", "essence.spawner.admin");

        Essence.TESTING = false;
        try {
            final List<String> mobOffer = completions(mobHolder, "spawner", "");
            assertTrue(mobOffer.contains("zombie"),
                    "tab completion hid the mob a holder of essence.spawner.zombie may set: " + mobOffer);
            assertFalse(mobOffer.contains("set"),
                    "tab completion offered /spawner set without essence.spawner.admin: " + mobOffer);
            assertFalse(mobOffer.contains("give"),
                    "tab completion offered /spawner give without essence.spawner.admin: " + mobOffer);
            assertFalse(mobOffer.contains("upgrade"),
                    "tab completion offered /spawner upgrade to a viewer denied essence.spawner.upgrade: " + mobOffer);

            final List<String> adminOffer = completions(admin, "spawner", "");
            assertTrue(adminOffer.contains("set"),
                    "tab completion hid /spawner set from a holder of essence.spawner.admin: " + adminOffer);
            assertTrue(adminOffer.contains("give"),
                    "tab completion hid /spawner give from a holder of essence.spawner.admin: " + adminOffer);

            final List<String> upgradeOffer = completions(upgradeHolder, "spawner", "");
            assertTrue(upgradeOffer.contains("upgrade"),
                    "tab completion hid /spawner upgrade from a holder of essence.spawner.upgrade: " + upgradeOffer);
            assertFalse(upgradeOffer.contains("set"),
                    "tab completion offered /spawner set without essence.spawner.admin: " + upgradeOffer);

            assertFalse(completions(mobHolder, "spawner", "give", "").contains("gate_spawner_admin"),
                    "tab completion offered player names on /spawner give without essence.spawner.admin");
            assertFalse(completions(mobHolder, "spawner", "set", "").contains("zombie"),
                    "tab completion offered mob names on /spawner set without essence.spawner.admin");
            assertTrue(completions(admin, "spawner", "give", "").contains("gate_spawner_zombie"),
                    "tab completion hid player names on /spawner give from a holder of essence.spawner.admin");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void kitCompletionFollowsThePerKitNode() {
        this.ess.getKits().addKit("gate_starter", Collections.singletonList("stone 1"), 0L);
        this.ess.getKits().addKit("gate_vip", Collections.singletonList("diamond 1"), 0L);
        final PlayerMock starter = addPlayer("gate_kit_starter", "essence.kit", "essence.kits.gate_starter");
        final PlayerMock plain = addPlayer("gate_kit_plain", "essence.kit");
        final PlayerMock giver = addPlayer("gate_kit_giver", "essence.kit", "essence.kit.others");

        Essence.TESTING = false;
        try {
            final List<String> starterOffer = completions(starter, "kit", "");
            assertTrue(starterOffer.contains("gate_starter"),
                    "tab completion hid the kit a holder of essence.kits.gate_starter may claim: " + starterOffer);
            assertFalse(starterOffer.contains("gate_vip"),
                    "tab completion offered a kit without its essence.kits.<kit> node: " + starterOffer);

            assertFalse(completions(plain, "kit", "").contains("gate_starter"),
                    "tab completion offered a kit to a viewer without essence.kits.<kit>");
            assertFalse(completions(starter, "kit", "gate_starter", "").contains("gate_kit_plain"),
                    "tab completion offered player names without essence.kit.others");
            assertTrue(completions(giver, "kit", "gate_starter", "").contains("gate_kit_plain"),
                    "tab completion hid player names from a holder of essence.kit.others");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void jailCompletionsFollowTheJailNodes() throws Exception {
        this.ess.getJails().setJail("gate_cell", new Location(this.world, 3.5D, 64.0D, 3.5D));
        final PlayerMock warden = addPlayer("gate_jail_warden", "essence.togglejail");
        addPlayer("gate_jail_target", "essence.togglejail");
        final PlayerMock deleter = addPlayer("gate_jail_deleter", "essence.deljail");

        Essence.TESTING = false;
        try {
            final List<String> players = completions(warden, "togglejail", "");
            assertTrue(players.contains("gate_jail_target"),
                    "tab completion hid an online player from /togglejail: " + players);
            final List<String> jails = completions(warden, "togglejail", "gate_jail_target", "");
            assertTrue(jails.contains("gate_cell"),
                    "tab completion hid a jail from /togglejail: " + jails);
            assertTrue(completions(deleter, "deljail", "").contains("gate_cell"),
                    "tab completion hid a jail from /deljail: " + completions(deleter, "deljail", ""));
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void homeCompletionsFollowTheHomeNodes() throws Exception {
        final PlayerMock owner = addPlayer("gate_home_owner", "essence.home");
        this.ess.getUser(owner).setHome("base", new Location(this.world, 2.5D, 64.0D, 2.5D));
        final PlayerMock visitor = addPlayer("gate_home_visitor", "essence.home", "essence.home.others");
        final PlayerMock deleter = addPlayer("gate_home_deleter", "essence.delhome");
        this.ess.getUser(deleter).setHome("den", new Location(this.world, 4.5D, 64.0D, 4.5D));

        Essence.TESTING = false;
        try {
            final List<String> owned = completions(owner, "home", "");
            assertTrue(owned.contains("base"),
                    "tab completion hid the player's own home from /home: " + owned);
            assertFalse(owned.contains("bed"),
                    "tab completion offered /home bed without essence.home.bed: " + owned);
            assertFalse(owned.contains("gate_home_owner:"),
                    "tab completion offered another player's homes without essence.home.others: " + owned);

            final List<String> other = completions(visitor, "home", "gate_home_owner:");
            assertTrue(other.contains("gate_home_owner:base"),
                    "tab completion hid another player's home from a holder of essence.home.others: " + other);
            assertFalse(completions(owner, "delhome", "").contains("gate_home_owner:"),
                    "tab completion offered another player's homes on /delhome without essence.delhome.others");
            assertTrue(completions(deleter, "delhome", "").contains("den"),
                    "tab completion hid the player's own home on /delhome: " + completions(deleter, "delhome", ""));
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void mailSubcommandsFollowTheirNodes() {
        final PlayerMock reader = addPlayer("gate_mail_reader", "essence.mail");
        final PlayerMock sender = addPlayer("gate_mail_sender", "essence.mail", "essence.mail.send");

        Essence.TESTING = false;
        try {
            final List<String> readOffer = completions(reader, "mail", "");
            assertTrue(readOffer.contains("read"),
                    "tab completion hid /mail read from a holder of essence.mail: " + readOffer);
            assertFalse(readOffer.contains("send"),
                    "tab completion offered /mail send without essence.mail.send: " + readOffer);
            assertFalse(readOffer.contains("sendall"),
                    "tab completion offered /mail sendall without essence.mail.sendall: " + readOffer);
            final List<String> sendOffer = completions(sender, "mail", "");
            assertTrue(sendOffer.contains("send"),
                    "tab completion hid /mail send from a holder of essence.mail.send: " + sendOffer);
            assertFalse(sendOffer.contains("sendall"),
                    "tab completion offered /mail sendall without essence.mail.sendall: " + sendOffer);
            assertFalse(completions(reader, "mail", "send", "").contains("gate_mail_sender"),
                    "tab completion offered player names on /mail send without essence.mail.send");
            assertTrue(completions(sender, "mail", "send", "").contains("gate_mail_reader"),
                    "tab completion hid player names on /mail send from a holder of essence.mail.send");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void reportSubcommandsFollowTheirNodes() {
        final PlayerMock filer = addPlayer("gate_report_filer", "essence.report");
        final PlayerMock viewer = addPlayer("gate_reports_viewer", "essence.reports", "essence.reports.view");
        final PlayerMock manager = addPlayer("gate_reports_manager", "essence.reports", "essence.reports.view",
                "essence.reports.manage");
        this.ess.getReports().submit(filer.getUniqueId(), filer.getName(), viewer.getUniqueId(), viewer.getName(),
                "grief");

        Essence.TESTING = false;
        try {
            final List<String> viewOffer = completions(viewer, "reports", "");
            assertTrue(viewOffer.contains("info"),
                    "tab completion hid /reports info from a holder of essence.reports.view: " + viewOffer);
            assertFalse(viewOffer.contains("claim"),
                    "tab completion offered /reports claim without essence.reports.manage: " + viewOffer);
            assertFalse(viewOffer.contains("list"),
                    "tab completion offered /reports list without essence.reports.list: " + viewOffer);

            final List<String> manageOffer = completions(manager, "reports", "");
            assertTrue(manageOffer.contains("claim"),
                    "tab completion hid /reports claim from a holder of essence.reports.manage: " + manageOffer);
            assertTrue(manageOffer.contains("close"),
                    "tab completion hid /reports close from a holder of essence.reports.manage: " + manageOffer);
            assertFalse(manageOffer.contains("list"),
                    "tab completion offered /reports list without essence.reports.list: " + manageOffer);

            assertFalse(completions(filer, "reports", "info", "").contains("1"),
                    "tab completion offered a report id to a viewer without a report view node");
            assertTrue(completions(filer, "report", "").contains("gate_reports_viewer"),
                    "tab completion hid a visible player from /report: " + completions(filer, "report", ""));
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void consoleCompletionsStillOfferTheAdminWords() {
        final List<String> warps = consoleCompletions("warps", "");
        assertTrue(warps.contains("reload"),
                "the console was not offered /warps reload: " + warps);
        final List<String> hologram = consoleCompletions("hologram", "");
        assertTrue(hologram.contains("delete"),
                "the console was not offered /hologram delete: " + hologram);
        final List<String> npc = consoleCompletions("npc", "");
        assertTrue(npc.contains("create"),
                "the console was not offered /npc create: " + npc);
        final List<String> ticket = consoleCompletions("ticket", "");
        assertTrue(ticket.contains("claim"),
                "the console was not offered /ticket claim: " + ticket);
        final List<String> spawner = consoleCompletions("spawner", "");
        assertTrue(spawner.contains("give"),
                "the console was not offered /spawner give: " + spawner);
    }

    private PlayerMock addPlayer(final String name, final String... nodes) {
        final PlayerMock player = this.server.addPlayer(name);
        this.ess.getUser(player);
        for (final String node : nodes) {
            grant(player, node);
        }
        return player;
    }

    private void grant(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, true));
    }

    private void deny(final PlayerMock player, final String node) {
        this.attachments.add(player.addAttachment(this.ess, node, false));
    }

    private List<String> completions(final PlayerMock player, final String commandName, final String... args) {
        final User user = this.ess.getUser(player);
        final EssenceCommand command = command(commandName);
        return command.tabComplete(this.server, user, commandName, null, args);
    }

    private List<String> consoleCompletions(final String commandName, final String... args) {
        final CommandSource console = new CommandSource(this.ess, this.server.getConsoleSender());
        final EssenceCommand command = command(commandName);
        return command.tabComplete(this.server, console, commandName, null, args);
    }

    private EssenceCommand command(final String name) {
        try {
            final Class<?> type = Class.forName(EssenceCommand.class.getPackage().getName() + ".Command" + name);
            final EssenceCommand command = (EssenceCommand) type.getDeclaredConstructor().newInstance();
            command.setEssence(this.ess);
            return command;
        } catch (final ReflectiveOperationException ex) {
            throw new IllegalStateException("no command class for /" + name, ex);
        }
    }
}
