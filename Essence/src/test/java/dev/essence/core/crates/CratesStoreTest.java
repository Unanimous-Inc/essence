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
package dev.essence.core.crates;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the crate store's own rules: loot weights decide the roll and zero-weight drops are never rolled, entries
 * with unknown materials or no usable loot are skipped, block bindings are written to and read from
 * {@code crates.yml}, a key carries the crate id it opens, and a config candidate changes nothing until applied.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CratesStoreTest {

    private static final String THREE_WEIGHT_CRATES = "crates:\n"
            + "  weighted:\n"
            + "    display-name: '&aWeighted'\n"
            + "    key:\n"
            + "      material: TRIPWIRE_HOOK\n"
            + "      name: '&aWeighted Key'\n"
            + "    loot:\n"
            + "      - material: DIAMOND\n"
            + "        amount: 1\n"
            + "        weight: 1\n"
            + "      - material: GOLD_INGOT\n"
            + "        amount: 2\n"
            + "        weight: 3\n"
            + "      - material: EMERALD\n"
            + "        amount: 5\n"
            + "        weight: 0\n"
            + "blocks: []\n";

    private ServerMock server;
    private Essence ess;
    private WorldMock world;

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.world = this.server.addSimpleWorld("crates");
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void clearCratesFile() {
        try {
            Files.deleteIfExists(cratesFile().toPath());
        } catch (final IOException ex) {
            throw new AssertionError("could not clear crates.yml for the next case", ex);
        }
        this.ess.reload();
    }

    @Test
    public void weightsDecideTheChanceAndAZeroWeightDropIsNeverRolled() {
        writeCratesFile(THREE_WEIGHT_CRATES);
        this.ess.reload();
        final Crates crates = this.ess.getCrates();
        assertNotNull(crates, "the plugin has no crates store");
        final CrateDefinition crate = crates.get("weighted");
        assertNotNull(crate, "the weighted crate was not read from crates.yml");
        assertEquals(2, crate.getLoot().size(),
                "the zero-weight EMERALD drop should have been skipped, leaving 2 drops: " + crate.getLoot().size());
        assertEquals(4, crate.totalWeight(), "the total weight of 1 + 3 drops should be 4");
        assertEquals(25.0D, crate.chanceOf(crate.getLoot().get(0)), 0.001D,
                "a weight of 1 of 4 should be a 25% chance");

        final Random random = new Random(20261227L);
        int diamonds = 0;
        int golds = 0;
        for (int i = 0; i < 4000; i++) {
            final LootEntry rolled = crates.roll(crate, random);
            if (rolled.getMaterial() == Material.DIAMOND) {
                diamonds++;
            } else if (rolled.getMaterial() == Material.GOLD_INGOT) {
                golds++;
            } else {
                throw new AssertionError("a zero-weight drop was rolled: " + rolled.getMaterial());
            }
        }
        assertEquals(4000, diamonds + golds, "every roll should land on a positive-weight drop");
        assertTrue(diamonds > 800 && diamonds < 1200,
                "a 25% drop was rolled " + diamonds + " times in 4000, which is outside the 20%..30% band");
        assertTrue(golds > 2800 && golds < 3200,
                "a 75% drop was rolled " + golds + " times in 4000, which is outside the 70%..80% band");
    }

    @Test
    public void brokenCratesAndUnknownBlockBindingsAreSkipped() {
        writeCratesFile("crates:\n"
                + "  good:\n"
                + "    display-name: '&aGood'\n"
                + "    loot:\n"
                + "      - material: DIAMOND\n"
                + "        weight: 1\n"
                + "  unknown_material:\n"
                + "    loot:\n"
                + "      - material: NOT_A_REAL_MATERIAL\n"
                + "        weight: 1\n"
                + "  zero_weight:\n"
                + "    loot:\n"
                + "      - material: DIAMOND\n"
                + "        weight: 0\n"
                + "blocks:\n"
                + "  - world: crates\n"
                + "    x: 1\n"
                + "    y: 64\n"
                + "    z: 1\n"
                + "    crate: missing_crate\n"
                + "  - world: crates\n"
                + "    x: 2\n"
                + "    y: 64\n"
                + "    z: 2\n"
                + "    crate: good\n");
        this.ess.reload();
        final Crates crates = this.ess.getCrates();
        assertNotNull(crates.get("good"), "the usable crate was skipped");
        assertNull(crates.get("unknown_material"), "a crate whose only drop names an unknown material was kept");
        assertNull(crates.get("zero_weight"), "a crate whose only drop has zero weight was kept");
        assertTrue(crates.get("good").getKeyMaterial() == Material.TRIPWIRE_HOOK,
                "a crate with no key material should default to TRIPWIRE_HOOK");
        assertEquals("good", crates.crateAt(new Location(this.world, 2, 64, 2)),
                "the binding to the usable crate was not loaded");
        assertNull(crates.crateAt(new Location(this.world, 1, 64, 1)),
                "a binding that names an unknown crate was still served");
    }

    @Test
    public void bindAndUnbindWriteAndReadTheBlock() {
        writeCratesFile(THREE_WEIGHT_CRATES);
        this.ess.reload();
        final Crates crates = this.ess.getCrates();
        final Location location = new Location(this.world, 7, 65, 7);

        assertTrue(crates.bindBlock("weighted", location), "binding a block to an existing crate returned false");
        assertEquals("weighted", crates.crateAt(location), "the bound block did not resolve to its crate");
        final String afterBind = readCratesFile();
        assertTrue(afterBind.contains("crate: weighted") && afterBind.contains("x: 7"),
                "the binding was not written to crates.yml: [" + afterBind + "]");
        assertFalse(crates.bindBlock("no_such_crate", location), "binding an unknown crate should be refused");

        assertEquals("weighted", crates.unbindBlock(location), "unbinding returned the wrong crate");
        assertNull(crates.crateAt(location), "the unbound block still resolved to a crate");
        assertFalse(readCratesFile().contains("crate: weighted"),
                "the unbound block is still in crates.yml: [" + readCratesFile() + "]");
        assertNull(crates.unbindBlock(location), "unbinding a block that is not a crate should return null");
    }

    @Test
    public void aKeyCarriesItsCrateAndPlainItemsDoNot() {
        writeCratesFile(THREE_WEIGHT_CRATES);
        this.ess.reload();
        final Crates crates = this.ess.getCrates();
        final CrateDefinition crate = crates.get("weighted");
        final ItemStack key = CrateKey.create(this.ess, crate);
        assertEquals(Material.TRIPWIRE_HOOK, key.getType(), "the key should use the crate's key material");
        assertNotNull(key.getItemMeta(), "the key carries no item metadata");
        assertTrue(key.getItemMeta().getDisplayName().contains("Weighted Key"),
                "the key name was not coloured from key.name: [" + key.getItemMeta().getDisplayName() + "]");
        assertEquals("weighted", CrateKey.crateIdOf(this.ess, key),
                "the key did not carry the crate id it was made for");
        assertNull(CrateKey.crateIdOf(this.ess, new ItemStack(Material.TRIPWIRE_HOOK)),
                "a plain item with no crate key data was read as a key");
        assertNull(CrateKey.crateIdOf(this.ess, null), "a null item was read as a key");
    }

    @Test
    public void aCandidateChangesNothingUntilItIsApplied() throws Exception {
        writeCratesFile(THREE_WEIGHT_CRATES);
        this.ess.reload();
        final Crates crates = this.ess.getCrates();
        assertNull(crates.get("second"), "precondition: the file has no second crate yet");

        writeCratesFile(THREE_WEIGHT_CRATES.replace("blocks: []\n", "")
                + "  second:\n"
                + "    display-name: '&bSecond'\n"
                + "    loot:\n"
                + "      - material: EMERALD\n"
                + "        weight: 1\n"
                + "blocks: []\n");
        final Crates.Candidate candidate = crates.readCandidate();
        assertNotNull(candidate, "the candidate file did not parse");
        assertNull(crates.get("second"), "reading a candidate changed the crates the plugin serves");
        crates.applyCandidate(candidate);
        assertNotNull(crates.get("second"), "applying the candidate did not serve the new crate");
        assertEquals(2, crates.all().size(), "the applied snapshot should hold the old and new crate");
    }

    private File cratesFile() {
        return new File(this.ess.getDataFolder(), "crates.yml");
    }

    private void writeCratesFile(final String yaml) {
        try {
            Files.write(cratesFile().toPath(), yaml.getBytes(StandardCharsets.UTF_8));
        } catch (final IOException ex) {
            throw new AssertionError("could not write crates.yml for the case", ex);
        }
    }

    private String readCratesFile() {
        try {
            return new String(Files.readAllBytes(cratesFile().toPath()), StandardCharsets.UTF_8);
        } catch (final IOException ex) {
            throw new AssertionError("crates.yml was never written", ex);
        }
    }
}
