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
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import org.bukkit.ChatColor;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that {@code /essence doctor} names a kit whose price it could not read, and stays quiet about a price it could.
 *
 * <p>A kit's price is {@code command-costs.kit-<name>} in {@code config.yml}. {@code Settings#_getCommandCosts} scrubs
 * the value — {@code $}, the currency symbol and every non-word character — and hands it to
 * {@code Double.parseDouble}, so a price written with a unit, {@code '100 gems'}, becomes {@code 100gems}, the parse
 * throws, and the key is <em>dropped</em>. {@code getCommandCost} then answers zero and the kit is free. The only trace
 * is one load-time line reading {@code Invalid command cost for: kit-<name>}, which names neither the key path nor the
 * consequence, and which the rotated log loses.</p>
 */
public class EssenceDoctorKitCostTest {

    private static final String KIT = "costdoctor";
    private static final String COST_KEY = "command-costs.kit-" + KIT;
    private static final String SHARED_COST_KEY = "command-costs.kit-kit";
    private static final String SLASH_COST_KEY = "command-costs./kit-" + KIT;
    private static final String RAW_PRICE = "100 gems";

    private static Essence ess;
    private static ServerMock server;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void writeKit() throws Exception {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final String yaml = "kits:\n"
            + "  " + KIT + ":\n"
            + "    delay: 0\n"
            + "    items:\n"
            + "    - stone 1\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        ess.getKits().reloadConfig();
        assertTrue(ess.getKits().getKitKeys().contains(KIT),
                "kits.yml did not load its '" + KIT + "' kit, so no case here is reading the kit it names");
    }

    @AfterEach
    public void clearExtraPrices() throws Exception {
        settings().getConfig().removeProperty(SHARED_COST_KEY);
        settings().getConfig().removeProperty(SLASH_COST_KEY);
        settings().getConfig().writeNow();
        settings().reloadConfig();
    }

    /** The broken price is reported with the kit, the value as written and the key to fix. */
    @Test
    public void aPriceThatCouldNotBeReadIsReportedAsAFreeKit() throws Exception {
        settings().getConfig().removeProperty(COST_KEY);
        writeRawPrice(RAW_PRICE);

        // The premise, stated before anything is read from the command: the file holds a price, and the plugin serves
        // none, so the kit really is free. A fixture that quietly priced the kit would make the finding vacuous.
        assertEquals(RAW_PRICE, settings().getConfig().getString(COST_KEY, null),
                "the fixture did not leave " + RAW_PRICE + " at " + COST_KEY + ", so there is no unreadable price");
        assertEquals(0, settings().getCommandCost("kit-" + KIT).signum(),
                "the plugin read " + settings().getCommandCost("kit-" + KIT) + " from " + RAW_PRICE
                        + ", so that price was parsed and the kit is not free");

        final String said = this.doctor();
        assertTrue(said.contains(KIT),
                "the doctor did not name the kit whose price it could not read: " + said);
        assertTrue(said.contains(RAW_PRICE),
                "the doctor did not quote the price as it was written, so an owner cannot see what to change: " + said);
        assertTrue(said.contains(COST_KEY),
                "the doctor did not name the key that holds the unreadable price: " + said);
        assertTrue(said.contains("Problems found: 1 (of 2 checks)"),
                "the count does not name how many checks ran: one broken price out of two checks should read "
                        + "'Problems found: 1 (of 2 checks)': " + said);
    }

    /** A price the plugin did read is not a finding, and the clean line says how many checks ran. */
    @Test
    public void aReadablePriceProducesTheCleanLine() throws Exception {
        writeNumericPrice(100.0);
        assertEquals(0, settings().getCommandCost("kit-" + KIT).compareTo(new java.math.BigDecimal("100")),
                "the fixture's own price did not reach the plugin, so this direction proves nothing: "
                        + settings().getCommandCost("kit-" + KIT));

        final String said = this.doctor();
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("no configuration problems"),
                "a readable price produced a finding, so the command reports noise as problems: " + said);
        assertTrue(said.contains("(2 checks)"),
                "the clean line does not say how many checks ran: " + said);
        assertFalse(said.contains(COST_KEY), "the clean line named a key that holds a price the plugin read: " + said);
    }

    /** A price the owner deliberately set to zero is a number, and a free kit that was meant to be free is no finding. */
    @Test
    public void aDeliberateZeroPriceIsNotAFinding() throws Exception {
        writeNumericPrice(0.0);
        assertEquals(0, settings().getCommandCost("kit-" + KIT).signum(),
                "the fixture's own zero price did not reach the plugin, so this direction proves nothing: "
                        + settings().getCommandCost("kit-" + KIT));

        final String said = this.doctor();
        assertFalse(said.contains(KIT),
                "the doctor reported a kit the owner priced at zero on purpose, so its findings cannot be believed: "
                        + said);
        assertTrue(said.contains("(2 checks)"),
                "the clean line does not say how many checks ran: " + said);
    }

    /** A kit with no price at all is not a finding either. */
    @Test
    public void aKitWithNoPriceProducesTheCleanLine() throws Exception {
        settings().getConfig().removeProperty(COST_KEY);
        settings().getConfig().writeNow();
        settings().reloadConfig();
        assertEquals(0, settings().getCommandCost("kit-" + KIT).signum(), "the fixture left a price on the kit");

        final String said = this.doctor();
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("no configuration problems"),
                "a kit with no price produced a finding: " + said);
    }

    /** An unreadable family price is reported once, with the value as written and the key to fix. */
    @Test
    public void anUnreadableSharedKitPriceIsReportedForEveryKit() throws Exception {
        settings().getConfig().removeProperty(COST_KEY);
        writeSharedPrice(RAW_PRICE);

        // The premise: the family key holds a price, the plugin serves none for it or for the kit that falls back to
        // it, so every kit without its own price is free.
        assertEquals(RAW_PRICE, settings().getConfig().getString(SHARED_COST_KEY, null),
                "the fixture did not leave " + RAW_PRICE + " at " + SHARED_COST_KEY
                        + ", so there is no unreadable shared price");
        assertEquals(0, settings().getCommandCost("kit-kit").signum(),
                "the plugin read " + settings().getCommandCost("kit-kit") + " from " + RAW_PRICE
                        + ", so that shared price was parsed");
        assertEquals(0, settings().getCommandCost("kit-" + KIT).signum(),
                "the fixture's kit has its own served price, so it is not free through the shared price");

        final String said = this.doctor();
        assertTrue(said.contains(SHARED_COST_KEY),
                "the doctor did not name the shared price key that holds the unreadable value: " + said);
        assertTrue(said.contains(RAW_PRICE),
                "the doctor did not quote the shared price as it was written, so an owner cannot see what to change: "
                        + said);
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("every kit"),
                "the doctor did not say that every kit without its own price is free: " + said);
        assertTrue(said.contains("Problems found: 1 (of 2 checks)"),
                "the count does not name how many checks ran: one broken shared price out of two checks should read "
                        + "'Problems found: 1 (of 2 checks)': " + said);
    }

    /** A shared price the plugin did read is not a finding, and the clean line says how many checks ran. */
    @Test
    public void aReadableSharedKitPriceProducesTheCleanLine() throws Exception {
        settings().getConfig().removeProperty(COST_KEY);
        writeSharedPrice("50");
        assertEquals(0, settings().getCommandCost("kit-kit").compareTo(new java.math.BigDecimal("50")),
                "the fixture's shared price did not reach the plugin, so this direction proves nothing: "
                        + settings().getCommandCost("kit-kit"));

        final String said = this.doctor();
        assertTrue(said.toLowerCase(java.util.Locale.ENGLISH).contains("no configuration problems"),
                "a readable shared price produced a finding, so the command reports noise as problems: " + said);
        assertTrue(said.contains("(2 checks)"),
                "the clean line does not say how many checks ran: " + said);
        assertFalse(said.contains(SHARED_COST_KEY),
                "the clean line named a key that holds a price the plugin read: " + said);
    }

    /** A shared price the owner deliberately set to zero is a number, and no finding. */
    @Test
    public void aDeliberateZeroSharedPriceIsNotAFinding() throws Exception {
        settings().getConfig().removeProperty(COST_KEY);
        writeSharedPrice("0");
        assertEquals(0, settings().getCommandCost("kit-kit").signum(),
                "the fixture's zero shared price did not reach the plugin, so this direction proves nothing: "
                        + settings().getCommandCost("kit-kit"));

        final String said = this.doctor();
        assertFalse(said.contains(SHARED_COST_KEY),
                "the doctor reported a shared price the owner set to zero on purpose: " + said);
        assertTrue(said.contains("(2 checks)"),
                "the clean line does not say how many checks ran: " + said);
    }

    /** A price key the plugin never reads because the owner wrote a leading slash is reported with the fix. */
    @Test
    public void aSlashPrefixedPriceKeyIsReported() throws Exception {
        settings().getConfig().removeProperty(COST_KEY);
        settings().getConfig().removeProperty(SHARED_COST_KEY);
        writeSlashPrice("100");

        assertEquals("100", settings().getConfig().getString(SLASH_COST_KEY, null),
                "the fixture did not leave 100 at " + SLASH_COST_KEY + ", so there is no slash-prefixed key");
        assertEquals(0, settings().getCommandCost("kit-" + KIT).signum(),
                "the kit is not free, so the slash-prefixed price was read");

        final String said = this.doctor();
        assertTrue(said.contains("/kit-" + KIT),
                "the doctor did not name the slash-prefixed key as written so the owner can find it: " + said);
        assertTrue(said.contains("use kit-" + KIT),
                "the doctor did not name the key the owner should use instead: " + said);
        assertTrue(said.contains("Problems found: 1 (of 2 checks)"),
                "the count does not name how many checks ran: one slash-prefixed key out of two checks should read "
                        + "'Problems found: 1 (of 2 checks)': " + said);
    }

    private void writeSlashPrice(final String price) throws Exception {
        settings().getConfig().setProperty(SLASH_COST_KEY, price);
        settings().getConfig().writeNow();
        settings().reloadConfig();
    }

    private void writeSharedPrice(final String price) throws Exception {
        settings().getConfig().setProperty(SHARED_COST_KEY, price);
        settings().getConfig().writeNow();
        settings().reloadConfig();
    }

    private void writeRawPrice(final String price) throws Exception {
        settings().getConfig().setProperty(COST_KEY, price);
        settings().getConfig().writeNow();
        settings().reloadConfig();
    }

    private void writeNumericPrice(final double price) throws Exception {
        settings().getConfig().setProperty(COST_KEY, price);
        settings().getConfig().writeNow();
        settings().reloadConfig();
    }

    private static Settings settings() {
        return (Settings) ess.getSettings();
    }

    /** Runs {@code /essence doctor} as the console and answers everything it said. */
    private String doctor() {
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();
        while (console.nextMessage() != null) {
            // Drop whatever the fixture queued, so the text read below is this command's.
        }
        Essence.TESTING = false;
        try {
            assertTrue(server.dispatchCommand(console, "essence doctor"), "the server does not know /essence doctor");
        } finally {
            Essence.TESTING = true;
        }
        final StringBuilder read = new StringBuilder();
        String next = console.nextMessage();
        while (next != null) {
            read.append(next).append('\n');
            next = console.nextMessage();
        }
        return ChatColor.stripColor(read.toString());
    }
}
