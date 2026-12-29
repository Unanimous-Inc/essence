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
package dev.essence.core.taxing;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the taxing module: the tax is percent plus flat, capped and exempt below a threshold; an offline player is
 * taxed exactly once per run; a payout reaches every stored player or only the online ones; a refused record leaves
 * every balance alone; {@code /tax} shows the last run and the next one; and the module switch stops both.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TaxingModuleTest {

    private ServerMock server;
    private Essence ess;
    private byte[] shippedConfig;
    private final List<PermissionAttachment> attachments = new ArrayList<>();

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        try {
            this.shippedConfig = Files.readAllBytes(new File(this.ess.getDataFolder(), "config.yml").toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not read the config.yml the plugin wrote", ex);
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
        this.restoreConfig();
        this.deleteTaxingFile();
        this.ess.reload();
    }

    @Test
    public void theTaxIsPercentPlusFlatCappedAndExemptBelowTheThreshold() throws Exception {
        this.configure(10.0D, 10.0D, 40.0D, 100.0D, 0.0D, false);

        assertEquals(0, BigDecimal.ZERO.compareTo(this.ess.getTaxing().taxOn(BigDecimal.valueOf(100.0D))),
                "a balance at the exemption threshold was taxed");
        assertEquals(0, BigDecimal.valueOf(20.10D).compareTo(this.ess.getTaxing().taxOn(BigDecimal.valueOf(101.0D))),
                "a balance just above the threshold did not pay percent plus flat");
        assertEquals(0, BigDecimal.valueOf(40.0D).compareTo(this.ess.getTaxing().taxOn(BigDecimal.valueOf(10000.0D))),
                "the cap did not bound a large balance's tax");
    }

    @Test
    public void anOfflinePlayerIsTaxedExactlyOnce() throws Exception {
        this.configure(10.0D, 0.0D, 1000.0D, 0.0D, 0.0D, false);
        final PlayerMock player = this.server.addPlayer("tax_offline");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.valueOf(1000.0D));
        player.disconnect();

        this.ess.getTaxing().runNow();

        final BigDecimal after = this.ess.getUser(player.getUniqueId()).getMoney();
        assertEquals(0, BigDecimal.valueOf(900.0D).compareTo(after),
                "an offline player was not taxed exactly once: balance after the run is " + after);
    }

    @Test
    public void aPayoutPaysEveryStoredPlayerOrOnlyTheOnlineOnes() throws Exception {
        final PlayerMock online = this.server.addPlayer("tax_payout_online");
        final PlayerMock offline = this.server.addPlayer("tax_payout_offline");
        this.ess.getUser(online).setMoney(BigDecimal.ZERO);
        this.ess.getUser(offline).setMoney(BigDecimal.ZERO);
        final java.util.UUID offlineId = offline.getUniqueId();
        offline.disconnect();

        this.configure(0.0D, 0.0D, 0.0D, 0.0D, 50.0D, false);
        this.ess.getTaxing().runNow();
        assertEquals(0, BigDecimal.valueOf(50.0D).compareTo(this.ess.getUser(online.getUniqueId()).getMoney()),
                "the online player was not paid the payout");
        assertEquals(0, BigDecimal.valueOf(50.0D).compareTo(this.ess.getUser(offlineId).getMoney()),
                "online-only is false but the offline player was not paid");

        this.configure(0.0D, 0.0D, 0.0D, 0.0D, 25.0D, true);
        this.ess.getTaxing().runNow();
        assertEquals(0, BigDecimal.valueOf(75.0D).compareTo(this.ess.getUser(online.getUniqueId()).getMoney()),
                "the online player was not paid the online-only payout");
        assertEquals(0, BigDecimal.valueOf(50.0D).compareTo(this.ess.getUser(offlineId).getMoney()),
                "online-only is true but the offline player was paid");
    }

    @Test
    public void aRefusedRecordLeavesEveryBalanceAlone() throws Exception {
        this.configure(10.0D, 0.0D, 1000.0D, 0.0D, 0.0D, false);
        final PlayerMock player = this.server.addPlayer("tax_refused");
        final User user = this.ess.getUser(player);
        user.setMoney(BigDecimal.valueOf(1000.0D));
        this.deleteTaxingFile();
        assertTrue(new File(this.ess.getDataFolder(), Taxing.FILE_NAME).mkdirs(),
                "could not replace taxing.yml with a directory for the case");

        boolean threw = false;
        try {
            this.ess.getTaxing().runNow();
        } catch (final IllegalStateException refused) {
            threw = true;
        }
        assertTrue(threw, "a refused taxing.yml record did not refuse the run");
        assertEquals(0, BigDecimal.valueOf(1000.0D).compareTo(user.getMoney()),
                "a refused record still taxed the player: balance is " + user.getMoney());
    }

    @Test
    public void theTaxViewShowsTheLastRunAndTheNextOne() throws Exception {
        this.configure(10.0D, 0.0D, 1000.0D, 0.0D, 0.0D, false);
        final PlayerMock admin = this.server.addPlayer("tax_admin");
        this.ess.getUser(admin).setMoney(BigDecimal.valueOf(1000.0D));
        grant(admin, "essence.tax", "essence.tax.admin");

        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(admin, "tax");
            final String first = plain(drain(admin));
            assertTrue(first.contains("No tax run has been recorded yet"),
                    "an empty record did not say no run had happened: [" + first + "]");

            this.server.dispatchCommand(admin, "tax run");
            final String ran = plain(drain(admin));
            assertTrue(ran.contains("Tax run recorded"),
                    "an on-demand run was not confirmed: [" + ran + "]");
            final Taxing.Run recorded = this.ess.getTaxing().lastRun();
            assertTrue(recorded != null && recorded.taxedPlayers() >= 1,
                    "the on-demand run recorded no taxed players");
            assertTrue(recorded.taxTotal().compareTo(BigDecimal.ZERO) > 0,
                    "the on-demand run recorded no tax total");

            this.server.dispatchCommand(admin, "tax");
            final String view = plain(drain(admin));
            assertTrue(view.contains("Last run"), "the tax view did not list the last run: [" + view + "]");
            assertTrue(view.contains("Next tax run in"), "the tax view did not list the next run: [" + view + "]");

            final PlayerMock broad = this.server.addPlayer("tax_broad");
            drain(broad);
            grant(broad, "essence.tax");
            this.server.dispatchCommand(broad, "tax");
            final String allowed = plain(drain(broad));
            assertTrue(allowed.contains("Next tax run in"),
                    "a holder of essence.tax alone was refused the /tax view: [" + allowed + "]");

            final PlayerMock plain = this.server.addPlayer("tax_no_perm");
            drain(plain);
            this.server.dispatchCommand(plain, "tax");
            final String refused = plain(drain(plain));
            assertTrue(refused.contains("You do not have the"),
                    "a player with neither tax node was not refused: [" + refused + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void theModuleSwitchStopsTheTaskAndRefusesTheCommand() throws Exception {
        final PlayerMock admin = this.server.addPlayer("tax_off");
        grant(admin, "essence.tax", "essence.tax.admin");
        this.setModuleEnabled(false);

        assertFalse(this.ess.getTaxing().nextRunAt() > 0L,
                "with the taxing module off the scheduler still has a next run");
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(admin, "tax");
            final String refusal = plain(drain(admin));
            assertTrue(refusal.contains("disabled"),
                    "with the taxing module off /tax was not refused as disabled: [" + refusal + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void changingTheIntervalOnReloadReschedulesTheTaxTask() throws Exception {
        this.writeConfigValue("taxing.interval-seconds", 1L);
        this.ess.reload();
        final long now = System.currentTimeMillis();
        final long next = this.ess.getTaxing().nextRunAt();
        assertTrue(next > 0L, "the taxing task has no next run after reloading with the module on");
        assertTrue(next - now <= 5000L,
                "reloading taxing.interval-seconds to 1 left the next run " + (next - now) + " ms away");
    }

    private void writeConfigValue(final String path, final Object value) throws IOException {
        final File file = this.configFile();
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set(path, value);
        config.save(file);
    }

    private void configure(final double percent, final double flat, final double cap, final double exemptBelow,
                           final double payout, final boolean onlineOnly) throws IOException {
        final File file = this.configFile();
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("taxing.tax.percent", percent);
        config.set("taxing.tax.flat", flat);
        config.set("taxing.tax.cap", cap);
        config.set("taxing.tax.exempt-below", exemptBelow);
        config.set("taxing.payout.amount", payout);
        config.set("taxing.payout.online-only", onlineOnly);
        config.save(file);
        this.ess.reload();
    }

    private void setModuleEnabled(final boolean enabled) throws IOException {
        final File file = this.configFile();
        final YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        config.set("modules.taxing.enabled", enabled);
        config.save(file);
        this.ess.reload();
    }

    private File configFile() {
        return new File(this.ess.getDataFolder(), "config.yml");
    }

    private void restoreConfig() {
        try {
            Files.write(this.configFile().toPath(), this.shippedConfig);
        } catch (final IOException ex) {
            throw new AssertionError("could not restore config.yml", ex);
        }
    }

    private void deleteTaxingFile() {
        final File file = new File(this.ess.getDataFolder(), Taxing.FILE_NAME);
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
