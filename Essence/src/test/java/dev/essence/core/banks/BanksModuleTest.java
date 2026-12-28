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
package dev.essence.core.banks;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.placeholders.PlaceholderSupport;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the banks module: a currency declared in {@code banks.yml} starts a wallet at its starting balance,
 * {@code /bank deposit} buys it at its rate and writes the wallet before serving it, {@code /bank withdraw} sells it
 * back, another player's balances need {@code essence.banks.others}, interest pays on the schedule and stops at the
 * cap, {@code %essence_bank_<currency>%} shows a balance, a refused write moves nothing, and
 * {@code modules.banks.enabled: false} refuses the command.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class BanksModuleTest {

    private static final String GEMS = "currencies:\n"
            + "  gems:\n"
            + "    symbol: '*'\n"
            + "    starting-balance: 5\n"
            + "    rate: 2.0\n"
            + "    interest-percent: 10.0\n"
            + "    interest-cap: 20.0\n";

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
        clearBanksFile();
        restoreConfigFile();
        this.ess.reload();
    }

    @Test
    public void aDepositBuysTheCurrencyAndWritesTheWalletFirst() throws Exception {
        writeBanksFile(GEMS);
        this.ess.reload();
        final PlayerMock player = this.server.addPlayer("bank_deposit");
        final User user = this.ess.getUser(player);
        user.setMoney(new BigDecimal("1000"));
        grant(player, "essence.bank");

        Essence.TESTING = false;
        try {
            send(player, "bank deposit gems 10");
            final String said = plain(drain(player));
            assertTrue(said.contains("15"), "the deposit did not report the new wallet: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("980")) == 0,
                    "a deposit of 10 gems at rate 2 left " + user.getMoney() + " instead of 980");
            final String file = readBanksFile();
            assertTrue(file.contains(player.getUniqueId().toString()),
                    "the wallet was not written to banks.yml: [" + file + "]");
            assertTrue(file.contains("15.0") || file.contains("15"),
                    "the new balance was not written to banks.yml: [" + file + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aWithdrawalSellsTheCurrencyAtItsRate() throws Exception {
        writeBanksFile(GEMS);
        this.ess.reload();
        final PlayerMock player = this.server.addPlayer("bank_withdraw");
        final User user = this.ess.getUser(player);
        user.setMoney(new BigDecimal("1000"));
        grant(player, "essence.bank");

        Essence.TESTING = false;
        try {
            send(player, "bank withdraw gems 4");
            final String said = plain(drain(player));
            assertTrue(said.contains("1"), "the withdrawal did not report the remaining wallet: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("1008")) == 0,
                    "withdrawing 4 gems at rate 2 left " + user.getMoney() + " instead of 1008");

            send(player, "bank withdraw gems 4");
            final String refused = plain(drain(player));
            assertTrue(refused.contains("less than that"),
                    "a withdrawal larger than the wallet was not refused: [" + refused + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("1008")) == 0,
                    "a refused withdrawal still paid " + user.getMoney());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void anotherPlayersBalanceNeedsItsOwnNode() throws Exception {
        writeBanksFile(GEMS);
        this.ess.reload();
        final PlayerMock owner = this.server.addPlayer("bank_owner");
        final PlayerMock viewer = this.server.addPlayer("bank_viewer");
        this.ess.getUser(owner);
        this.ess.getUser(viewer);
        grant(viewer, "essence.bank");

        Essence.TESTING = false;
        try {
            send(viewer, "bank balance gems bank_owner");
            final String denied = plain(drain(viewer));
            assertTrue(denied.contains("essence.banks.others"),
                    "without essence.banks.others the refusal must name the node: [" + denied + "]");

            grant(viewer, "essence.banks.others");
            send(viewer, "bank balance gems bank_owner");
            final String allowed = plain(drain(viewer));
            assertTrue(allowed.contains("5"),
                    "with essence.banks.others the wallet was not shown: [" + allowed + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aPlayerNameWhereTheCurrencyWouldBeShowsTheirWallets() throws Exception {
        writeBanksFile(GEMS);
        this.ess.reload();
        final PlayerMock owner = this.server.addPlayer("bank_named");
        final PlayerMock viewer = this.server.addPlayer("bank_asker");
        this.ess.getUser(owner);
        this.ess.getUser(viewer);
        grant(viewer, "essence.bank", "essence.banks.others");

        Essence.TESTING = false;
        try {
            send(viewer, "bank balance bank_named");
            final String said = plain(drain(viewer));
            assertTrue(said.contains("Wallets of bank_named"),
                    "a player named in the currency slot did not get their wallets: [" + said + "]");
            assertTrue(said.contains("gems"),
                    "the answer named no currency: [" + said + "]");
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void aRefusedWriteMovesNothing() throws Exception {
        writeBanksFile(GEMS);
        this.ess.reload();
        final PlayerMock player = this.server.addPlayer("bank_refused");
        final User user = this.ess.getUser(player);
        user.setMoney(new BigDecimal("1000"));
        grant(player, "essence.bank");
        clearBanksFile();
        assertTrue(banksFile().mkdirs(), "could not replace banks.yml with a directory for the case");

        Essence.TESTING = false;
        try {
            send(player, "bank deposit gems 1");
            final String said = plain(drain(player));
            assertTrue(said.contains("could not save"),
                    "a refused write did not say the change was not saved: [" + said + "]");
            assertTrue(user.getMoney().compareTo(new BigDecimal("1000")) == 0,
                    "a refused wallet write still charged " + user.getMoney());
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void interestPaysOnTheScheduleAndStopsAtTheCap() throws Exception {
        writeBanksFile(GEMS);
        this.ess.reload();
        final PlayerMock player = this.server.addPlayer("bank_interest");
        final User user = this.ess.getUser(player);
        user.setMoney(new BigDecimal("1000"));
        grant(player, "essence.bank");

        Essence.TESTING = false;
        try {
            send(player, "bank deposit gems 5");
            drain(player);
            assertEquals(new BigDecimal("10.00"), this.ess.getBanks().balance(player.getUniqueId(), "gems"),
                    "the wallet did not start at the starting balance plus the deposit");

            final int credited = this.ess.getBanks().payInterest();
            assertEquals(1, credited, "the interest round did not credit the wallet");
            assertEquals(new BigDecimal("11.00"), this.ess.getBanks().balance(player.getUniqueId(), "gems"),
                    "10% of 10 should have paid 1.00");

            this.ess.getBanks().credit(player.getUniqueId(), "gems", new BigDecimal("500"));
            this.ess.getBanks().payInterest();
            final BigDecimal capped = this.ess.getBanks().balance(player.getUniqueId(), "gems");
            assertEquals(new BigDecimal("531.00"), capped,
                    "a payout past the currency's cap of 20 should have paid 20, leaving 531.00, not " + capped);
        } finally {
            Essence.TESTING = true;
        }
    }

    @Test
    public void thePlaceholderShowsTheWalletBalance() throws Exception {
        writeBanksFile(GEMS);
        this.ess.reload();
        final PlayerMock player = this.server.addPlayer("bank_placeholder");
        this.ess.getUser(player);

        assertEquals("5.00", PlaceholderSupport.bank(this.ess, player, "bank_gems"),
                "the bank placeholder did not show the starting balance");
        assertNull(PlaceholderSupport.bank(this.ess, player, "bank_unknown"),
                "an unknown currency still produced a placeholder value");
    }

    @Test
    public void theModuleSwitchRefusesTheCommandAndWritesNothing() throws Exception {
        writeBanksFile(GEMS);
        final PlayerMock player = this.server.addPlayer("bank_off");
        this.ess.getUser(player);
        grant(player, "essence.bank");
        writeModuleEnabled("banks", false);
        this.ess.reload();
        clearBanksFile();

        Essence.TESTING = false;
        try {
            send(player, "bank balance");
            final String refusal = plain(drain(player));
            assertTrue(refusal.contains("disabled"),
                    "with the banks module off /bank was not refused as disabled: [" + refusal + "]");
            assertFalse(banksFile().exists(), "with the banks module off /bank still wrote banks.yml");
        } finally {
            Essence.TESTING = true;
        }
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

    private File banksFile() {
        return new File(this.ess.getDataFolder(), "banks.yml");
    }

    private void clearBanksFile() {
        final File file = banksFile();
        final File[] children = file.isDirectory() ? file.listFiles() : null;
        if (children != null) {
            for (final File child : children) {
                child.delete();
            }
        }
        file.delete();
    }

    private void writeBanksFile(final String yaml) {
        clearBanksFile();
        try {
            Files.write(banksFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write banks.yml for the case", ex);
        }
    }

    private String readBanksFile() {
        try {
            return new String(Files.readAllBytes(banksFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("banks.yml was never written", ex);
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
