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
package dev.essence.core.enchants;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the enchantment store and item code: definitions with unknown triggers, unknown effect types or no usable
 * effects are skipped, chances are clamped, {@link Enchants#setChance} writes the file before serving the new value
 * and leaves both unchanged on a refused write, a candidate reload changes nothing until applied, and item lore
 * replaces rather than duplicates an enchantment's line.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class EnchantsStoreTest {

    private static final String ENCHANTS_FILE = "enchants:\n"
            + "  inferno:\n"
            + "    display-name: '&cInferno'\n"
            + "    trigger: hit\n"
            + "    chance: 100\n"
            + "    max-level: 3\n"
            + "    effects:\n"
            + "      - type: damage\n"
            + "        amount: 2\n"
            + "  broken_trigger:\n"
            + "    trigger: sneeze\n"
            + "    effects:\n"
            + "      - type: damage\n"
            + "        amount: 1\n"
            + "  broken_effect:\n"
            + "    trigger: hit\n"
            + "    effects:\n"
            + "      - type: teleport\n"
            + "        amount: 1\n"
            + "  negative_chance:\n"
            + "    trigger: hit\n"
            + "    chance: -25\n"
            + "    effects:\n"
            + "      - type: heal\n"
            + "        amount: 1\n";

    private ServerMock server;
    private Essence ess;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void clearEnchantsFile() {
        final File file = enchantsFile();
        if (file.exists()) {
            file.setWritable(true);
        }
        try {
            Files.deleteIfExists(file.toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear enchants.yml for the next case", ex);
        }
        this.ess.reload();
    }

    @Test
    public void brokenDefinitionsAreSkippedAndChancesAreClamped() {
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        final Enchants enchants = this.ess.getEnchants();
        assertNotNull(enchants.get("inferno"), "the usable enchantment was skipped");
        assertNull(enchants.get("broken_trigger"), "an enchantment with an unknown trigger was kept");
        assertNull(enchants.get("broken_effect"), "an enchantment with no usable effect was kept");
        assertNotNull(enchants.get("negative_chance"), "the negative-chance enchantment should clamp to zero, not skip");
        assertEquals(0.0D, enchants.get("negative_chance").getChance(), 0.001D,
                "a negative chance was not clamped to 0");
        assertEquals(EnchantTrigger.HIT, enchants.get("inferno").getTrigger(), "the hit trigger was not parsed");
        assertEquals(2.0D, enchants.get("inferno").getEffects().get(0).getAmount(), 0.001D,
                "the damage amount was not read");
    }

    @Test
    public void setChanceWritesBeforeServingAndARefusedWriteChangesNothing() {
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        final Enchants enchants = this.ess.getEnchants();
        final CustomEnchantment updated = enchants.setChance("inferno", 40.0D);
        assertNotNull(updated, "setChance refused an existing enchantment");
        assertEquals(40.0D, enchants.get("inferno").getChance(), 0.001D, "the new chance was not served");
        assertTrue(readEnchantsFile().contains("chance: 40.0"),
                "the new chance was not written to enchants.yml: [" + readEnchantsFile() + "]");

        final File file = enchantsFile();
        assertTrue(file.setWritable(false), "could not make enchants.yml read-only for the refusal case");
        try {
            assertThrows(IllegalStateException.class, () -> enchants.setChance("inferno", 75.0D),
                    "a write the file refused did not throw");
            assertEquals(40.0D, enchants.get("inferno").getChance(), 0.001D,
                    "a refused write still changed the chance the plugin serves");
            file.setWritable(true);
            assertTrue(readEnchantsFile().contains("chance: 40.0"),
                    "a refused write still changed the chance on disk: [" + readEnchantsFile() + "]");
        } finally {
            file.setWritable(true);
        }
    }

    @Test
    public void aCandidateChangesNothingUntilItIsApplied() throws Exception {
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        final Enchants enchants = this.ess.getEnchants();
        writeEnchantsFile(ENCHANTS_FILE.replace("display-name: '&cInferno'", "display-name: '&4Inferno'"));
        final Enchants.Candidate candidate = enchants.readCandidate();
        assertEquals(ChatColor.translateAlternateColorCodes('&', "&cInferno"), enchants.get("inferno").display(),
                "reading a candidate changed the enchantment the plugin serves");
        enchants.applyCandidate(candidate);
        assertEquals(ChatColor.translateAlternateColorCodes('&', "&4Inferno"), enchants.get("inferno").display(),
                "applying the candidate did not serve the new display name");
    }

    @Test
    public void itemLoreIsReplacedRatherThanDuplicated() {
        writeEnchantsFile(ENCHANTS_FILE);
        this.ess.reload();
        final Enchants enchants = this.ess.getEnchants();
        final CustomEnchantment inferno = enchants.get("inferno");
        final ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        final ItemMeta meta = sword.getItemMeta();
        assertNotNull(meta, "the test sword carries no metadata");
        meta.setLore(java.util.Collections.singletonList(ChatColor.GRAY + "A trusted blade"));
        sword.setItemMeta(meta);

        EnchantItem.apply(this.ess, enchants, sword, inferno, 1);
        EnchantItem.apply(this.ess, enchants, sword, inferno, 3);
        assertEquals(3, EnchantItem.levelOf(this.ess, sword, "inferno"), "re-applying did not store the new level");
        final List<String> lore = sword.getItemMeta().getLore();
        assertNotNull(lore, "the item has no lore after applying the enchantment");
        int enchantLines = 0;
        for (final String line : lore) {
            if (ChatColor.stripColor(line).startsWith("Inferno ")) {
                enchantLines++;
            }
        }
        assertEquals(1, enchantLines, "re-applying duplicated the enchantment lore line: " + lore);
        assertTrue(lore.contains(ChatColor.GRAY + "A trusted blade"), "applying an enchantment dropped existing lore");
        assertTrue(ChatColor.stripColor(String.join("\n", lore)).contains("Inferno III"),
                "the lore did not show the new level: " + lore);

        final ItemStack book = EnchantItem.book(this.ess, enchants, inferno, 2);
        assertEquals(Material.ENCHANTED_BOOK, book.getType(), "the enchantment book is not an enchanted book");
        assertEquals(2, EnchantItem.levelOf(this.ess, book, "inferno"), "the book does not carry its level");
        assertEquals(0, EnchantItem.levelOf(this.ess, new ItemStack(Material.DIAMOND_SWORD), "inferno"),
                "a plain sword was read as enchanted");
    }

    private File enchantsFile() {
        return new File(this.ess.getDataFolder(), "enchants.yml");
    }

    private void writeEnchantsFile(final String yaml) {
        try {
            Files.write(enchantsFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write enchants.yml for the case", ex);
        }
    }

    private String readEnchantsFile() {
        try {
            return new String(Files.readAllBytes(enchantsFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("enchants.yml was never written", ex);
        }
    }
}
