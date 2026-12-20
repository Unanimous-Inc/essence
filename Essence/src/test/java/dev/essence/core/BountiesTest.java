package dev.essence.core;

import dev.essence.core.config.EssenceConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BountiesTest {
    private Essence ess;

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        TestTeardown.settleAsyncWork(MockBukkit.getMock());
        MockBukkit.unmock();
    }

    @Test
    public void poolsAccumulatePerPlayer() {
        final Bounties bounties = ess.getBounties();
        assertEquals(0, bounties.get("Steve").compareTo(BigDecimal.ZERO));

        assertEquals(0, bounties.add("Steve", new BigDecimal("10")).compareTo(new BigDecimal("10")));
        assertEquals(0, bounties.add("Steve", new BigDecimal("5")).compareTo(new BigDecimal("15")));
        assertEquals(0, bounties.get("steve").compareTo(new BigDecimal("15")));
        assertEquals(0, bounties.get("Alex").compareTo(BigDecimal.ZERO));
    }

    @Test
    public void claimingHandsOverThePoolAndClearsIt() {
        final Bounties bounties = ess.getBounties();
        bounties.add("Steve", new BigDecimal("25"));

        assertEquals(0, bounties.claim("Steve").compareTo(new BigDecimal("25")));
        assertNull(bounties.claim("Steve"), "a claimed pool must not be claimable twice");
        assertEquals(0, bounties.get("Steve").compareTo(BigDecimal.ZERO));
    }

    /**
     * The pool is spelled {@code Steve:} in {@code bounties.yml}, the casing a hand-edited file carries because
     * {@code Bounties#add} writes the lowercased name. The claim has to reach the configured key, and the removal is
     * read back from the file as well as from the store: a claim that only drops the map entry is undone by the next
     * load, which offers the same pool again to the next killer.
     */
    @Test
    public void claimingAMixedCasePoolClearsItFromMemoryAndFromDisk() throws IOException {
        this.writeBountiesYml("Steve", "25");
        ess.getBounties().reloadConfig();
        assertEquals(0, ess.getBounties().get("steve").compareTo(new BigDecimal("25")),
                "bounties.yml did not load its 'Steve' pool, so the claim below proves nothing");

        final BigDecimal claimed = ess.getBounties().claim("steve");

        assertNotNull(claimed,
                "claiming the 'Steve' pool handed the killer nothing: if Bounties#claim stopped returning the total it removed, or returned null for a pool the store holds, the money is dropped instead of paid out");
        assertEquals(0, claimed.compareTo(new BigDecimal("25")),
                "claiming the 'Steve' pool did not hand the killer its 25: if Bounties#claim stopped reading the entry with bounties.get(key) before removing it, the pool is dropped without being paid out");
        assertTrue(ess.getBounties().top().isEmpty(),
                "the configured 'Steve' pool is still in the store after it was claimed: if Bounties#claim still drops only the lowercased map entry, the entry the claim was asked to remove is left behind");

        final String written = this.readBountiesYml();
        assertFalse(written.contains("Steve:"),
                "the claim paid the pool out while bounties.yml still declares it, so the next restart offers it again and the same money is paid twice: the claim has to clear the key as the file spells it, not removeProperty(\"bounties.\" + key) on the lowercased path; file was: " + written);
        ess.getBounties().reloadConfig();
        assertEquals(0, ess.getBounties().get("steve").compareTo(BigDecimal.ZERO),
                "the claimed pool came back after the store was reloaded, which is what a restart does: if Bounties#claim still clears the lowercased path, the configured node survives and the pool is payable a second time; file was: " + written);
    }

    @Test
    public void claimingALowercasePoolClearsItFromTheFileToo() throws IOException {
        this.writeBountiesYml("steve", "15");
        ess.getBounties().reloadConfig();
        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("15")),
                "bounties.yml did not load its lowercase pool, so the claim below proves nothing");

        final BigDecimal claimed = ess.getBounties().claim("Steve");
        assertNotNull(claimed, "claiming the lowercase pool the store holds returned nothing: a rewrite that only finds a key the file spells differently would leave this null");
        assertEquals(0, claimed.compareTo(new BigDecimal("15")),
                "claiming the lowercase pool did not hand over its 15");

        final String written = this.readBountiesYml();
        assertFalse(written.contains("steve:"),
                "a pool whose key is already lowercase was claimed from the store but left in bounties.yml: the configured-key lookup has to keep the ordinary spelling working, so a rewrite that only finds a key the file spells differently turns this red; file was: " + written);
        ess.getBounties().reloadConfig();
        assertEquals(0, ess.getBounties().get("steve").compareTo(BigDecimal.ZERO),
                "the claimed lowercase pool came back after a reload; file was: " + written);
    }

    @Test
    public void claimingAnUnknownNameLeavesEveryPoolAlone() throws IOException {
        this.writeBountiesYml("Steve", "25");
        ess.getBounties().reloadConfig();
        assertEquals(0, ess.getBounties().get("steve").compareTo(new BigDecimal("25")),
                "bounties.yml did not load its 'Steve' pool, so the refusal below is meant to leave a pool it never saw");

        assertNull(ess.getBounties().claim("Alex"),
                "claiming a name with no pool returned an amount: if Bounties#claim stopped returning null when the store holds no entry, BountyListener#onPlayerDeath pays bountyClaimed for a kill that had nothing on it");
        assertEquals(0, ess.getBounties().get("steve").compareTo(new BigDecimal("25")),
                "a refused claim took another player's pool with it: a claim that found nothing must leave the store exactly as it found it");
        assertTrue(this.readBountiesYml().contains("Steve:"),
                "a refused claim rewrote bounties.yml: the file is the store a restart reads, so a name that matched nothing must not touch it; file was: " + this.readBountiesYml());
    }

    @Test
    public void poolsSurviveAReload() {
        ess.getBounties().add("Steve", new BigDecimal("40"));

        ess.getBounties().reloadConfig();

        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("40")));
    }

    @Test
    public void topListsTheRichestFirst() {
        final Bounties bounties = ess.getBounties();
        bounties.add("Steve", new BigDecimal("10"));
        bounties.add("Alex", new BigDecimal("30"));

        final List<Bounties.Entry> top = bounties.top();

        assertEquals(2, top.size());
        assertEquals("Alex", top.get(0).getTarget());
        assertEquals("Steve", top.get(1).getTarget());
    }

    @Test
    public void amountsThatAreNotPositiveAreIgnored() {
        final Bounties bounties = ess.getBounties();
        bounties.add("Steve", BigDecimal.ZERO);
        bounties.add("Steve", new BigDecimal("-5"));

        assertEquals(0, bounties.get("Steve").compareTo(BigDecimal.ZERO));
        assertTrue(bounties.top().isEmpty());
    }

    /**
     * A claim whose write the disk refuses must not hand the money over: the pool is only gone once the file says so.
     * Before this, the pool left the snapshot, the queued save logged the refusal, the killer was paid, and
     * {@code bounties.yml} still named the pool for the next start to pay a second time.
     *
     * <p>The refusal is the disk's, not a stub: the plugin's data folder is made read-only for the claim and put
     * back afterwards, so the file keeps the pool it held and the reload below reads the file a restart reads.</p>
     */
    @Test
    public void aClaimTheDiskRefusesHandsNothingOverAndKeepsThePool() throws IOException {
        this.writeBountiesYml("Steve", "25");
        ess.getBounties().reloadConfig();
        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("25")),
                "the fixture's pool did not load, so the refused claim below proves nothing");

        final File folder = ess.getDataFolder();
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(folder.toPath());
        final BigDecimal claimed;
        try {
            Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"));
            claimed = ess.getBounties().claim("Steve");
        } finally {
            Files.setPosixFilePermissions(folder.toPath(), original);
        }

        assertNull(claimed,
                "claiming a pool whose bounties.yml could not be written handed " + claimed + " to the killer while "
                        + "the file still named the pool, so the next start pays the same bounty again");
        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("25")),
                "the refused claim dropped the pool from the store even though it was never paid out");
        ess.getBounties().reloadConfig();
        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("25")),
                "the pool is no longer in bounties.yml after a refused claim, so the money was lost rather than kept");
    }

    /**
     * Writes one pool into {@code bounties.yml} by hand, under the given key spelling, and leaves the store to be
     * reloaded by the caller. A hand-edited file is the only way a pool key keeps its capitals: {@code Bounties#add}
     * lowercases the name before it writes. The write queue is drained first, because a save still in flight would
     * otherwise land on top of this file or make the reload's {@code load()} abort, and the pool the store sees would
     * be a different one than the case names.
     *
     * @param key the player name to store the pool under, spelled exactly as the file should carry it
     * @param total the pool to store
     */
    private void writeBountiesYml(final String key, final String total) throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(ess.getDataFolder(), "bounties.yml");
        final String yaml = "bounties:\n"
            + "  " + key + ":\n"
            + "    total: " + total + "\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads {@code bounties.yml} back from disk once the store's queued writes have run, so the case sees the file a
     * restart reads rather than one caught mid-write.
     */
    private String readBountiesYml() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(ess.getDataFolder(), "bounties.yml");
        final StringBuilder builder = new StringBuilder();
        for (final String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }
}
