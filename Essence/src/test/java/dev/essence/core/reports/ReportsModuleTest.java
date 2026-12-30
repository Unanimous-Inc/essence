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
package dev.essence.core.reports;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.gui.MenuHolder;
import dev.essence.core.metrics.MetricsRegistry;
import dev.essence.core.metrics.MetricsWrapper;
import dev.essence.core.placeholders.PlaceholderSupport;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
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
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the reports module: {@code /report <player> <reason>} files a report into {@code reports.yml} and refuses a
 * second one inside the cooldown with the time left; a refused write sends nothing; the staff queue lists, shows,
 * claims, closes and dismisses reports, and shows a report only to staff holding the node of its status; the queue
 * screen claims from the menu; {@code %essence_reports_open%} counts what still waits; and
 * {@code modules.reports.enabled: false} refuses the commands and writes nothing.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ReportsModuleTest {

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
        clearReportsFile();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void reportFilesAReportForStaff() {
        final PlayerMock reporter = this.server.addPlayer("report_sender");
        final PlayerMock target = this.server.addPlayer("report_target");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        final PlayerMock staff = this.server.addPlayer("report_staff");
        this.ess.getUser(staff);
        grant(reporter, "essence.report");
        grant(staff, "essence.reports", "essence.reports.list", "essence.reports.view");

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " griefing the spawn");
            final String said = plain(drain(reporter));
            assertTrue(said.contains("was sent to staff"),
                    "a filed report was not confirmed to the reporter: [" + said + "]");
            final String file = readReportsFile();
            assertTrue(file.contains("reason: griefing the spawn"),
                    "the reason was not written to reports.yml: [" + file + "]");
            assertTrue(file.contains("status: open"), "the report was not written as open: [" + file + "]");
            assertTrue(file.contains(target.getName()),
                    "the reported player's name was not written to reports.yml: [" + file + "]");

            send(staff, "reports list");
            final String listed = plain(drain(staff));
            assertTrue(listed.contains(target.getName()),
                    "the staff queue did not list the reported player: [" + listed + "]");
            assertTrue(listed.contains("open"), "the staff queue did not show the report as open: [" + listed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSecondReportInsideTheCooldownIsRefusedWithTheTimeLeft() {
        final PlayerMock reporter = this.server.addPlayer("report_cd");
        final PlayerMock target = this.server.addPlayer("report_cd_target");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        grant(reporter, "essence.report");

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " first");
            drain(reporter);
            send(reporter, "report " + target.getName() + " second");
            final String said = plain(drain(reporter));
            assertTrue(said.contains("report again in"),
                    "a second report inside the cooldown was not refused with the time left: [" + said + "]");
            assertTrue(said.replaceAll("(?s).*report again in ", "").matches("(?s).*\\d.*"),
                    "the cooldown refusal did not name the time left: [" + said + "]");
            assertFalse(readReportsFile().contains("second"),
                    "the cooldown refusal still wrote the second report: [" + readReportsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aSecondOpenReportAboutTheSamePlayerIsRefused() {
        final PlayerMock reporter = this.server.addPlayer("report_dup");
        final PlayerMock target = this.server.addPlayer("report_dup_target");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        grant(reporter, "essence.report");
        writeCooldown(0);

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " first offence");
            final String first = plain(drain(reporter));
            assertTrue(first.contains("was sent to staff"),
                    "the first report was not filed: [" + first + "]");
            send(reporter, "report " + target.getName() + " second offence");
            final String second = plain(drain(reporter));
            assertTrue(second.contains("already") && second.contains(target.getName()),
                    "a second report about the same player while one is open was not refused naming the target: ["
                            + second + "]");
            assertFalse(readReportsFile().contains("second offence"),
                    "the duplicate refusal still wrote the second report: [" + readReportsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aClosedReportLetsTheSamePairFileAgain() {
        final PlayerMock reporter = this.server.addPlayer("report_reopen");
        final PlayerMock target = this.server.addPlayer("report_reopen_target");
        final PlayerMock staff = this.server.addPlayer("report_reopen_staff");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        this.ess.getUser(staff);
        grant(reporter, "essence.report");
        grant(staff, "essence.reports", "essence.reports.list", "essence.reports.view", "essence.reports.manage");
        writeCooldown(0);

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " first offence");
            drain(reporter);
            send(staff, "reports close 1");
            final String closed = plain(drain(staff));
            assertTrue(closed.contains("closed"), "closing the waiting report was not confirmed: [" + closed + "]");

            send(reporter, "report " + target.getName() + " second offence");
            final String said = plain(drain(reporter));
            assertTrue(said.contains("was sent to staff"),
                    "a new report about the same player after the first was closed was refused: [" + said + "]");
            assertTrue(readReportsFile().contains("second offence"),
                    "the new report after the close was not written to reports.yml: [" + readReportsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aClaimedReportStillBlocksAnotherAboutTheSamePlayer() {
        final PlayerMock reporter = this.server.addPlayer("report_claimed");
        final PlayerMock target = this.server.addPlayer("report_claimed_target");
        final PlayerMock staff = this.server.addPlayer("report_claimed_staff");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        this.ess.getUser(staff);
        grant(reporter, "essence.report");
        grant(staff, "essence.reports", "essence.reports.list", "essence.reports.view", "essence.reports.manage");
        writeCooldown(0);

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " first offence");
            drain(reporter);
            send(staff, "reports claim 1");
            final String claimed = plain(drain(staff));
            assertTrue(claimed.contains("now yours"), "claiming the report was not confirmed: [" + claimed + "]");

            send(reporter, "report " + target.getName() + " second offence");
            final String said = plain(drain(reporter));
            assertTrue(said.contains("already") && said.contains(target.getName()),
                    "a report about a player whose report is claimed was not refused naming them: [" + said + "]");
            assertFalse(readReportsFile().contains("second offence"),
                    "the claimed-report refusal still wrote the second report: [" + readReportsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aDifferentReportedPlayerIsStillAcceptedWhileOneWaits() {
        final PlayerMock reporter = this.server.addPlayer("report_other");
        final PlayerMock firstTarget = this.server.addPlayer("report_other_first");
        final PlayerMock secondTarget = this.server.addPlayer("report_other_second");
        this.ess.getUser(reporter);
        this.ess.getUser(firstTarget);
        this.ess.getUser(secondTarget);
        grant(reporter, "essence.report");
        writeCooldown(0);

        Essence.TESTING = false;
        try {
            send(reporter, "report " + firstTarget.getName() + " first offence");
            drain(reporter);
            send(reporter, "report " + secondTarget.getName() + " second offence");
            final String said = plain(drain(reporter));
            assertTrue(said.contains("was sent to staff"),
                    "a report about a different player was refused while another waited: [" + said + "]");
            final String file = readReportsFile();
            assertTrue(file.contains(secondTarget.getName()),
                    "the report about the other player was not written to reports.yml: [" + file + "]");
            assertTrue(file.contains("second offence"),
                    "the reason of the second report was not written to reports.yml: [" + file + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theDuplicateRefusalLeavesTheWaitingReportAsItWas() {
        final PlayerMock reporter = this.server.addPlayer("report_intact");
        final PlayerMock target = this.server.addPlayer("report_intact_target");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        grant(reporter, "essence.report");
        writeCooldown(0);

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " first offence");
            drain(reporter);
            final dev.essence.core.reports.Reports reports = this.ess.getReports();
            final dev.essence.core.reports.Reports.Report waiting =
                    reports.waitingReportBy(reporter.getUniqueId(), target.getUniqueId());
            assertTrue(waiting != null, "the filed report was not waiting for staff");
            final int waitingId = waiting.getId();

            send(reporter, "report " + target.getName() + " second offence");
            drain(reporter);

            final dev.essence.core.reports.Reports.Report after =
                    reports.waitingReportBy(reporter.getUniqueId(), target.getUniqueId());
            assertTrue(after != null, "the waiting report disappeared after the duplicate refusal");
            assertEquals(waitingId, after.getId(), "the duplicate refusal replaced the waiting report");
            assertEquals(1, reports.openCount(), "the duplicate refusal left more than one open report");
            assertTrue(readReportsFile().contains("first offence"),
                    "the waiting report's reason was lost: [" + readReportsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aDismissedReportLetsTheSamePairFileAgain() {
        final PlayerMock reporter = this.server.addPlayer("report_dismissed");
        final PlayerMock target = this.server.addPlayer("report_dismissed_target");
        final PlayerMock staff = this.server.addPlayer("report_dismissed_staff");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        this.ess.getUser(staff);
        grant(reporter, "essence.report");
        grant(staff, "essence.reports", "essence.reports.list", "essence.reports.view", "essence.reports.manage");
        writeCooldown(0);

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " first offence");
            drain(reporter);
            send(staff, "reports dismiss 1");
            final String dismissed = plain(drain(staff));
            assertTrue(dismissed.contains("dismissed"), "dismissing the report was not confirmed: [" + dismissed + "]");

            send(reporter, "report " + target.getName() + " second offence");
            final String said = plain(drain(reporter));
            assertTrue(said.contains("was sent to staff"),
                    "a new report about the same player after a dismissal was refused: [" + said + "]");
            assertTrue(readReportsFile().contains("second offence"),
                    "the new report after the dismissal was not written to reports.yml: [" + readReportsFile() + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteReportsThatNothingWasSent() throws Exception {
        final PlayerMock reporter = this.server.addPlayer("report_refused");
        final PlayerMock target = this.server.addPlayer("report_refused_target");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        grant(reporter, "essence.report", "essence.reports.view");
        clearReportsFile();
        assertTrue(reportsFile().mkdirs(), "could not replace reports.yml with a directory for the case");

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " refused");
            final String said = plain(drain(reporter));
            assertTrue(said.contains("could not be saved"),
                    "a refused write did not tell the reporter the report was not sent: [" + said + "]");
            assertTrue(said.contains("not sent"),
                    "the refusal did not say the report was not sent: [" + said + "]");
            assertEquals(0, this.ess.getReports().all().size(),
                    "a refused write still served the report in the queue: " + this.ess.getReports().all().size());
            assertEquals("0", PlaceholderSupport.reports(this.ess, reporter, "reports_open"),
                    "a refused write still counted towards the open reports");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void staffClaimCloseAndDismissMoveTheReportThroughTheQueue() {
        final PlayerMock reporter = this.server.addPlayer("report_flow");
        final PlayerMock target = this.server.addPlayer("report_flow_target");
        final PlayerMock staff = this.server.addPlayer("report_flow_staff");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        this.ess.getUser(staff);
        grant(reporter, "essence.report");
        grant(staff, "essence.reports", "essence.reports.list", "essence.reports.view",
                "essence.reports.manage");

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " first report");
            drain(reporter);
            send(staff, "reports claim 1");
            final String claimed = plain(drain(staff));
            assertTrue(claimed.contains("now yours"), "claiming a report was not confirmed: [" + claimed + "]");
            assertTrue(readReportsFile().contains("handler: report_flow_staff"),
                    "the claim did not write the staff member to reports.yml: [" + readReportsFile() + "]");

            send(staff, "reports close 1");
            final String closed = plain(drain(staff));
            assertTrue(closed.contains("closed"), "closing a report was not confirmed: [" + closed + "]");
            assertTrue(readReportsFile().contains("status: closed"),
                    "closing a report did not write its status: [" + readReportsFile() + "]");

            send(staff, "reports close 1");
            final String again = plain(drain(staff));
            assertTrue(again.contains("already"),
                    "closing a closed report was not refused: [" + again + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aReportIsVisibleOnlyToStaffHoldingTheNodeOfItsStatus() {
        final PlayerMock reporter = this.server.addPlayer("report_visible");
        final PlayerMock target = this.server.addPlayer("report_visible_target");
        final PlayerMock openOnly = this.server.addPlayer("report_open_only");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        this.ess.getUser(openOnly);
        grant(reporter, "essence.report");
        grant(openOnly, "essence.reports", "essence.reports.list", "essence.reports.view.open");

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " one");
            drain(reporter);

            send(openOnly, "reports info 1");
            final String seen = plain(drain(openOnly));
            assertTrue(seen.contains("one"), "a holder of the open node did not see an open report: [" + seen + "]");

            Essence.TESTING = true;
            this.ess.getReports().setStatus(1, Reports.Status.CLOSED, "console");
            Essence.TESTING = false;

            send(openOnly, "reports info 1");
            final String hidden = plain(drain(openOnly));
            assertTrue(hidden.contains("No report with that id is visible to you"),
                    "a closed report was shown to a holder of the open node only: [" + hidden + "]");
            assertFalse(hidden.contains("one"),
                    "the refusal leaked the reason of a report the staff member may not see: [" + hidden + "]");

            send(openOnly, "reports list");
            final String listed = plain(drain(openOnly));
            assertTrue(listed.contains("No reports to show"),
                    "the review queue listed a report this staff member may not see: [" + listed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theListCompletionOffersOnlyTheStatusesTheSenderMaySee() {
        final PlayerMock openOnly = this.server.addPlayer("report_completion_open");
        this.ess.getUser(openOnly);
        grant(openOnly, "essence.reports", "essence.reports.list", "essence.reports.view.open");

        Essence.TESTING = false;
        try {
            final PluginCommand command = this.server.getPluginCommand("reports");
            assertNotNull(command, "plugin.yml no longer declares /reports, so this case cannot complete it");
            final List<String> offered = this.ess.onTabComplete(openOnly, command, "reports",
                    new String[] {"list", ""});
            assertNotNull(offered, "/reports list returned null completions instead of a list");
            assertTrue(offered.contains("open"),
                    "the completion did not offer the status the sender may view: " + offered);
            assertFalse(offered.contains("closed"),
                    "the completion offered a report status the sender holds no node for: " + offered);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theOpenPlaceholderCountsWhatStillWaits() {
        final PlayerMock reporter = this.server.addPlayer("report_placeholder");
        final PlayerMock target = this.server.addPlayer("report_placeholder_target");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        grant(reporter, "essence.report");

        assertEquals("0", PlaceholderSupport.reports(this.ess, reporter, "reports_open"),
                "an empty queue did not count zero open reports");
        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " counted");
            drain(reporter);
            assertEquals("1", PlaceholderSupport.reports(this.ess, reporter, "reports_open"),
                    "a filed report did not count towards %essence_reports_open%");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theQueueScreenClaimsTheReportItLists() {
        final PlayerMock reporter = this.server.addPlayer("report_screen");
        final PlayerMock target = this.server.addPlayer("report_screen_target");
        final PlayerMock staff = this.server.addPlayer("report_screen_staff");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        this.ess.getUser(staff);
        grant(reporter, "essence.report");
        grant(staff, "essence.gui.use", "essence.reports", "essence.reports.manage",
                "essence.reports.list", "essence.reports.view");

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " screen case");
            drain(reporter);

            this.ess.getMenus().open(staff, MenuHolder.Type.MAIN, 0);
            this.clickEntry(staff, "reports");
            final MenuHolder page = this.holder(staff);
            assertEquals(MenuHolder.Type.REPORTS, page.getType(), "the reports tab did not open the review queue");
            assertTrue(page.getEntries().contains("1"),
                    "the review queue did not list the open report: " + page.getEntries());

            this.ess.getMenus().handleClick(staff, page, page.getEntries().indexOf("1") % MenuHolder.PAGE_SIZE,
                    ClickType.LEFT);
            final String said = plain(drain(staff));
            assertTrue(said.contains("now yours"), "claiming from the queue screen was not confirmed: [" + said + "]");
            assertEquals(Reports.Status.CLAIMED, this.ess.getReports().get(1).getStatus(),
                    "claiming from the queue screen did not move the report to claimed");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchRefusesTheCommandsAndWritesNothing() throws Exception {
        final PlayerMock reporter = this.server.addPlayer("report_off");
        final PlayerMock target = this.server.addPlayer("report_off_target");
        this.ess.getUser(reporter);
        this.ess.getUser(target);
        grant(reporter, "essence.report", "essence.reports", "essence.reports.list");
        writeModuleEnabled("reports", false);
        this.ess.reload();

        Essence.TESTING = false;
        try {
            send(reporter, "report " + target.getName() + " off");
            final String refusal = plain(drain(reporter));
            assertTrue(refusal.contains("disabled"),
                    "with the reports module off /report was not refused as disabled: [" + refusal + "]");
            assertFalse(reportsFile().exists(), "with the reports module off /report still wrote reports.yml");
        } finally {
            Essence.TESTING = true;
        }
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

    @Test
    public void aConfigFileReloadAppliesSettingsAndTheModuleSwitch() throws Exception {
        writeConfigValue("reports.cooldown-seconds", 13);
        writeConfigValue("reports.max-reason-length", 120);
        writeConfigValue("modules.reports.enabled", false);
        reloadConfigFile();
        assertEquals(13, this.ess.getReports().cooldownSeconds(),
                "a config.yml reload did not apply reports.cooldown-seconds");
        assertEquals(120, this.ess.getReports().maxReasonLength(),
                "a config.yml reload did not apply reports.max-reason-length");
        assertFalse(this.ess.getModules().isEnabled("reports"),
                "a config.yml reload did not switch the reports module off");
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

    private File reportsFile() {
        return new File(this.ess.getDataFolder(), "reports.yml");
    }

    private void clearReportsFile() {
        final File file = reportsFile();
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

    private String readReportsFile() {
        try {
            return new String(Files.readAllBytes(reportsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("reports.yml was never written", ex);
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

    private void writeCooldown(final int seconds) {
        final File file = new File(this.ess.getDataFolder(), "config.yml");
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("reports.cooldown-seconds", seconds);
        try {
            config.save(file);
        } catch (final IOException ex) {
            throw new AssertionError("could not write " + file + " for the case", ex);
        }
        this.ess.reload();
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
