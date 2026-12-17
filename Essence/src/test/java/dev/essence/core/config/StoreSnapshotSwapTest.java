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
package dev.essence.core.config;

import dev.essence.core.Essence;
import dev.essence.core.Kit;
import dev.essence.core.TestTeardown;
import dev.essence.core.config.reload.ConfigReloadService;
import dev.essence.core.config.reload.ReloadResult;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the shape every converted store's reload has: the live maps move behind one snapshot, a reload builds a whole
 * new one and publishes it with a single assignment on the tick the reload service promises, and a file the store
 * cannot use leaves the previous snapshot serving.
 *
 * <p>Each store gets two cases. The first writes a new value, asks for the reload, and reads the old value before the
 * scheduler ticks — nothing may change until the swap — then ticks and reads the new value, while a value the reader
 * took before the swap still holds the old text. The second writes a file that does not parse and proves the running
 * values survive, which is only observable if no half-built map was ever published.</p>
 *
 * <p>The plugin is loaded once for the whole class, as in {@code ConfigReloadTest}, and every case writes the file it
 * needs before it reloads, so no case depends on what the one before it left in a store.</p>
 */
public class StoreSnapshotSwapTest {

    private static final String WORLD = "swap_world";

    private static ServerMock server;
    private static Essence ess;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld(WORLD);
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @Test
    public void aWarningReadTakenBeforeTheSwapKeepsTheRecordItStartedWith() throws Exception {
        write("warn.yml", warningsWith("first record"));
        ess.getWarnings().reloadConfig();
        final List<dev.essence.core.Warnings.Warning> before = ess.getWarnings().get("Steve");
        assertEquals(1, before.size(), "the fixture warning did not load, so this case proves nothing");
        assertEquals("first record", before.get(0).getReason());

        write("warn.yml", warningsWith("second record"));
        final List<String> statuses = requestReload("warn.yml");
        assertEquals("first record", ess.getWarnings().get("Steve").get(0).getReason(),
                "the warning changed before the tick that swaps the candidate in, so a handler later in this tick"
                        + " can read a store that was swapped under it");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the warn.yml target, so nothing here proves how a candidate is swapped: "
                        + statuses);
        assertEquals("second record", ess.getWarnings().get("Steve").get(0).getReason(),
                "the reloaded warning is not served after the tick that swaps it in");
        assertEquals("first record", before.get(0).getReason(),
                "the read taken before the swap changed under the reader");
    }

    @Test
    public void aWarnFileThatDoesNotParseLeavesTheServedWarningsAlone() throws Exception {
        write("warn.yml", warningsWith("keep me"));
        ess.getWarnings().reloadConfig();

        write("warn.yml", "warnings: [Steve\n");
        final List<String> statuses = requestReload("warn.yml");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("REFUSED"),
                "the reload accepted a file that does not parse, so nothing here proves the old snapshot survived: "
                        + statuses);
        assertEquals("keep me", ess.getWarnings().get("Steve").get(0).getReason(),
                "a refused file replaced the warnings the plugin serves");
    }

    @Test
    public void aBountyReadTakenBeforeTheSwapKeepsThePoolItStartedWith() throws Exception {
        write("bounties.yml", bountiesWith(25));
        ess.getBounties().reloadConfig();
        final BigDecimal before = ess.getBounties().get("Steve");
        assertEquals(0, before.compareTo(new BigDecimal("25")),
                "the fixture pool did not load, so this case proves nothing");

        write("bounties.yml", bountiesWith(40));
        final List<String> statuses = requestReload("bounties.yml");
        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("25")),
                "the pool changed before the tick that swaps the candidate in");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the bounties.yml target: " + statuses);
        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("40")),
                "the reloaded pool is not served after the tick that swaps it in");
        assertEquals(0, before.compareTo(new BigDecimal("25")),
                "the read taken before the swap changed under the reader");
    }

    @Test
    public void aBountyFileThatDoesNotParseLeavesTheServedPoolsAlone() throws Exception {
        write("bounties.yml", bountiesWith(25));
        ess.getBounties().reloadConfig();

        write("bounties.yml", "bounties: [Steve\n");
        final List<String> statuses = requestReload("bounties.yml");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("REFUSED"),
                "the reload accepted a bounty file that does not parse: " + statuses);
        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("25")),
                "a refused file replaced the pools the plugin serves");
    }

    @Test
    public void aBossBarReadTakenBeforeTheSwapKeepsTheTextItStartedWith() throws Exception {
        write("bossbars.yml", bossBarsWith("before the swap"));
        ess.getBossBars().reloadConfig();
        final dev.essence.core.bossbar.BossBars.Bar before = ess.getBossBars().get("welcome");
        assertNotNull(before, "the fixture boss bar did not load, so this case proves nothing");

        write("bossbars.yml", bossBarsWith("after the swap"));
        final List<String> statuses = requestReload("bossbars.yml");
        assertEquals("before the swap", ess.getBossBars().get("welcome").getText(),
                "the bar changed before the tick that swaps the candidate in");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the bossbars.yml target: " + statuses);
        assertEquals("after the swap", ess.getBossBars().get("welcome").getText(),
                "the reloaded bar is not served after the tick that swaps it in");
        assertEquals("before the swap", before.getText(),
                "the read taken before the swap changed under the reader");
    }

    @Test
    public void aBossBarsFileThatDoesNotParseLeavesTheServedBarsAlone() throws Exception {
        write("bossbars.yml", bossBarsWith("keep me"));
        ess.getBossBars().reloadConfig();

        write("bossbars.yml", "bars: [welcome\n");
        final List<String> statuses = requestReload("bossbars.yml");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("REFUSED"),
                "the reload accepted a boss bar file that does not parse: " + statuses);
        assertEquals("keep me", ess.getBossBars().get("welcome").getText(),
                "a refused file replaced the bars the plugin serves");
    }

    @Test
    public void aJailReadTakenBeforeTheSwapKeepsTheCellItStartedWith() throws Exception {
        write("jail.yml", jailWith(WORLD));
        ess.getJails().reloadConfig();
        assertEquals(WORLD, ess.getJails().getJailWorld("cell"),
                "the fixture cell did not load, so this case proves nothing");

        write("jail.yml", jailWith("other_world"));
        final List<String> statuses = requestReload("jail.yml");
        assertEquals(WORLD, ess.getJails().getJailWorld("cell"),
                "the cell changed before the tick that swaps the candidate in");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the jail.yml target: " + statuses);
        assertEquals("other_world", ess.getJails().getJailWorld("cell"),
                "the reloaded cell is not served after the tick that swaps it in");
    }

    @Test
    public void aJailFileThatDoesNotParseLeavesTheServedCellsAlone() throws Exception {
        write("jail.yml", jailWith(WORLD));
        ess.getJails().reloadConfig();

        write("jail.yml", "jails: [cell\n");
        final List<String> statuses = requestReload("jail.yml");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("REFUSED"),
                "the reload accepted a jail file that does not parse: " + statuses);
        assertEquals(WORLD, ess.getJails().getJailWorld("cell"),
                "a refused file replaced the cells the plugin serves");
    }

    @Test
    public void aRandomTeleportReadTakenBeforeTheSwapKeepsTheSettingsItStartedWith() throws Exception {
        write("tpr.yml", tprWith(10));
        ess.getRandomTeleport().reloadConfig();
        assertEquals(10d, ess.getRandomTeleport().getMinRange("probe"), 0.0d,
                "the fixture location did not load, so this case proves nothing");

        write("tpr.yml", tprWith(20));
        final List<String> statuses = requestReload("tpr.yml");
        assertEquals(10d, ess.getRandomTeleport().getMinRange("probe"), 0.0d,
                "the range changed before the tick that swaps the candidate in");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the tpr.yml target: " + statuses);
        assertEquals(20d, ess.getRandomTeleport().getMinRange("probe"), 0.0d,
                "the reloaded range is not served after the tick that swaps it in");
        assertTrue(ess.getRandomTeleport().hasLocation("probe"), "the reloaded location is gone");
    }

    @Test
    public void aTprFileThatDoesNotParseLeavesTheServedLocationsAlone() throws Exception {
        write("tpr.yml", tprWith(10));
        ess.getRandomTeleport().reloadConfig();

        write("tpr.yml", "locations: [probe\n");
        final List<String> statuses = requestReload("tpr.yml");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("REFUSED"),
                "the reload accepted a tpr file that does not parse: " + statuses);
        assertEquals(10d, ess.getRandomTeleport().getMinRange("probe"), 0.0d,
                "a refused file replaced the locations the plugin serves");
    }

    @Test
    public void aPriceReadTakenBeforeTheSwapKeepsTheValueItStartedWith() throws Exception {
        write("worth.yml", worthWith("1.0"));
        ess.getWorth().reloadConfig();
        final ItemStack stack = new ItemStack(Material.STONE);
        final BigDecimal before = ess.getWorth().getPrice(ess, stack);
        assertNotNull(before, "the fixture price did not load, so this case proves nothing");
        assertEquals(0, before.compareTo(new BigDecimal("1.0")));

        write("worth.yml", worthWith("2.0"));
        final List<String> statuses = requestReload("worth.yml");
        assertEquals(0, ess.getWorth().getPrice(ess, stack).compareTo(new BigDecimal("1.0")),
                "the price changed before the tick that swaps the candidate in");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the worth.yml target: " + statuses);
        assertEquals(0, ess.getWorth().getPrice(ess, stack).compareTo(new BigDecimal("2.0")),
                "the reloaded price is not served after the tick that swaps it in");
        assertEquals(0, before.compareTo(new BigDecimal("1.0")),
                "the read taken before the swap changed under the reader");
    }

    @Test
    public void aWorthFileThatDoesNotParseLeavesTheServedPricesAlone() throws Exception {
        write("worth.yml", worthWith("1.0"));
        ess.getWorth().reloadConfig();

        write("worth.yml", "worth: [stone\n");
        final List<String> statuses = requestReload("worth.yml");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("REFUSED"),
                "the reload accepted a worth file that does not parse: " + statuses);
        assertEquals(0, ess.getWorth().getPrice(ess, new ItemStack(Material.STONE))
                .compareTo(new BigDecimal("1.0")), "a refused file replaced the prices the plugin serves");
    }

    @Test
    public void aKitReadTakenBeforeTheSwapKeepsTheItemsItStartedWith() throws Exception {
        write("kits.yml", kitsWith("stone 1"));
        ess.getKits().reloadConfig();
        final Map<String, Object> before = ess.getKits().getKit("probe");
        assertNotNull(before, "the fixture kit did not load, so this case proves nothing");
        assertEquals("stone 1", items(before));

        write("kits.yml", kitsWith("stone 16"));
        final List<String> statuses = requestReload("kits.yml");
        assertEquals("stone 1", items(ess.getKits().getKit("probe")),
                "the kit changed before the tick that swaps the candidate in");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("QUEUED"),
                "the reload did not reach the kits.yml target: " + statuses);
        assertEquals("stone 16", items(ess.getKits().getKit("probe")),
                "the reloaded kit is not served after the tick that swaps it in");
        assertEquals("stone 1", items(before),
                "the kit map taken before the swap changed under the reader that is granting it");
        final Kit grant = new Kit("probe", ess);
        assertEquals(Collections.singletonList("stone 16"), grant.getItems(),
                "a kit granted after the swap still reads the items from before it");
    }

    @Test
    public void aKitsFileThatDoesNotParseLeavesTheServedKitsAlone() throws Exception {
        write("kits.yml", kitsWith("stone 1"));
        ess.getKits().reloadConfig();

        write("kits.yml", "kits: [probe\n");
        final List<String> statuses = requestReload("kits.yml");
        server.getScheduler().performTicks(1L);

        assertTrue(statuses.contains("REFUSED"),
                "the reload accepted a kits file that does not parse: " + statuses);
        assertEquals("stone 1", items(ess.getKits().getKit("probe")),
                "a refused file replaced the kits the plugin serves");
    }

    /**
     * Asks for one file's reload and returns the statuses the service reports. The reader runs before this returns;
     * the swap is queued for the next tick, so a caller asserts on the old values before ticking.
     *
     * @param id the file to reload
     * @return the statuses, filled when the service reports back
     */
    private static List<String> requestReload(final String id) {
        final List<String> statuses = new ArrayList<>();
        final ConfigReloadService service = ess.getConfigReload();
        service.reload(Collections.singletonList(id), (List<ReloadResult> results) -> {
            for (final ReloadResult result : results) {
                statuses.add(result.status().name());
            }
        });
        return statuses;
    }

    private static String items(final Map<String, Object> kit) {
        assertNotNull(kit, "the kit is not in the store");
        final Object items = kit.get("items");
        assertTrue(items instanceof List, "the kit holds no item list: " + kit);
        final List<?> lines = (List<?>) items;
        assertEquals(1, lines.size(), "the fixture kit should hold exactly one line: " + lines);
        return String.valueOf(lines.get(0));
    }

    private static void write(final String name, final String content) throws IOException {
        Files.write(new File(ess.getDataFolder(), name).toPath(), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String warningsWith(final String reason) {
        return "warnings:\n"
                + "  Steve:\n"
                + "  - '1700000000000;Alex;" + reason + "'\n";
    }

    private static String bountiesWith(final int total) {
        return "bounties:\n"
                + "  Steve:\n"
                + "    total: " + total + "\n";
    }

    private static String bossBarsWith(final String text) {
        return "bars:\n"
                + "  welcome:\n"
                + "    text: " + text + "\n";
    }

    private static String jailWith(final String cellWorld) {
        return "jails:\n"
                + "  cell:\n"
                + "    world: " + cellWorld + "\n"
                + "    world-name: " + cellWorld + "\n"
                + "    x: 1.5\n"
                + "    y: 64.0\n"
                + "    z: 2.5\n"
                + "    yaw: 0.0\n"
                + "    pitch: 0.0\n";
    }

    private static String tprWith(final int minRange) {
        return "locations:\n"
                + "  probe:\n"
                + "    center:\n"
                + "      world: " + WORLD + "\n"
                + "      world-name: " + WORLD + "\n"
                + "      x: 1.0\n"
                + "      y: 64.0\n"
                + "      z: 2.0\n"
                + "      yaw: 0.0\n"
                + "      pitch: 0.0\n"
                + "    min-range: " + minRange + "\n"
                + "    max-range: 100\n";
    }

    private static String worthWith(final String price) {
        return "worth:\n"
                + "  STONE: " + price + "\n";
    }

    private static String kitsWith(final String item) {
        return "kits:\n"
                + "  probe:\n"
                + "    delay: 10\n"
                + "    items:\n"
                + "    - " + item + "\n";
    }
}
