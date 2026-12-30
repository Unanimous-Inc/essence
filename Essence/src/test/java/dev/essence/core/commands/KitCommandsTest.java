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
import dev.essence.core.Kit;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.bukkit.permissions.PermissionAttachment;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins what {@code /kit} hands out, who it hands it to, when it refuses and what happens when the inventory
 * cannot take the kit.
 *
 * <p>Four gates decide a claim, and each is exercised on its own so a change to one of them turns exactly one
 * case red: {@code Kit#checkPerms} (the {@code essence.kits.<kit>} node), {@code Kit#checkDelay} (the per-kit
 * {@code delay} in {@code kits.yml}), {@code Kits#getKit} (a name that is no longer configured), and
 * {@code Inventories#hasSpace} together with {@code Settings#isDropItemsIfFull} for a full inventory.</p>
 *
 * <p>The cooldown is driven by moving the stored kit timestamp into the past rather than by sleeping, because
 * {@code Kit#getNextUse} compares that timestamp against the current time and nothing else.</p>
 *
 * <p>{@code CommandkitresetTest} already pins that {@code /kitreset} normalises the kit name and clears the
 * stored timestamp; this class only pins the end-to-end form of the same claim: a kit refused on cooldown is
 * claimable again after the reset.</p>
 *
 * <p>{@code /delkit} removes the key as it is spelled in {@code kits.yml}, not a lowercased path that resolves to
 * a virtual node, so the starter kit is configured as {@code Starter:} and its removal is read back from the file
 * as well as from memory.</p>
 */
public class KitCommandsTest {

    private static final long HOUR_MS = 60L * 60L * 1000L;

    private static final int STORAGE_SIZE = 36;
    private static final int OFFHAND_SLOT = 40;

    private static ServerMock server;
    private static World world;
    private static Essence ess;
    private static Commandkit kit;
    private static Commandkitreset kitreset;
    private static Commanddelkit delkit;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        // The drop-items-if-full case puts the leftovers on the floor, which needs the player's world.
        world = server.addSimpleWorld("kitworld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        kit = new Commandkit();
        kit.setEssence(ess);
        kitreset = new Commandkitreset();
        kitreset.setEssence(ess);
        delkit = new Commanddelkit();
        delkit.setEssence(ess);
    }

    @AfterAll
    public static void tearDown() {
        Essence.TESTING = true;
        // Every claim writes a kit timestamp, and those saves run on the configuration write queue. Let any write
        // this class scheduled finish before the server is unmocked, so the next class does not inherit a task that
        // touches a map this class has already replaced.
        EssenceConfiguration.flushPendingWrites();
        TestTeardown.settleAsyncWork(server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    /**
     * Every case starts from the same three kits and from {@code drop-items-if-full} off, which is the shipped
     * default, so a case that flips it cannot leak into the next one.
     */
    @BeforeEach
    public void resetKits() throws Exception {
        Essence.TESTING = true;
        writeKitsYml();
        ess.getKits().reloadConfig();
        setDropItemsIfFull(false);
        clearDroppedItems();
        assertTrue(ess.getKits().getKitKeys().contains("starter"),
                "kits.yml did not load its 'Starter' key as the 'starter' kit, so no case here is claiming the kit it names");
    }

    /**
     * The starter kit is deliberately spelled {@code Starter:}, the casing an admin who edits {@code kits.yml} by
     * hand writes, because {@code Kits#removeKit} has to reach the configured key rather than a lowercased path.
     * The other two keys stay lowercase so the ordinary spellings are covered too. `/kit` and `/kitreset` accept
     * any casing on the command line regardless; that spelling is pinned in {@link CommandkitresetTest}.
     */
    private static void writeKitsYml() throws IOException {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final String yaml = "kits:\n"
            + "  Starter:\n"
            + "    delay: 3600\n"
            + "    items:\n"
            + "    - stonesword 1\n"
            + "    - stonepickaxe 1\n"
            + "    - stone 16\n"
            + "  vip:\n"
            + "    delay: 3600\n"
            + "    items:\n"
            + "    - diamond 3\n"
            + "  oneshot:\n"
            + "    delay: -1\n"
            + "    items:\n"
            + "    - apple 1\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    /** Writes kits.yml with the given body, for a case that needs a spelling the three shared kits do not use. */
    private static void writeKitsYml(final String yaml) throws IOException {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Flips {@code drop-items-if-full}, which {@code Settings} reads from its live configuration on every call,
     * so the full-inventory branch can be exercised without reloading the plugin.
     */
    private static void setDropItemsIfFull(final boolean value) {
        try {
            final Field field = ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(ess.getSettings());
            config.setProperty("drop-items-if-full", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field, so drop-items-if-full cannot be toggled", ex);
        }
    }

    private static PlayerMock newPlayer(final String name) {
        final PlayerMock player = server.addPlayer(name);
        player.teleport(world.getSpawnLocation());
        ess.getUser(player);
        drainMessages(player);
        return player;
    }

    /** A command body that is allowed to throw, so a permission-gated case can be driven from a lambda. */
    private interface PermittedRun {
        void run() throws Exception;
    }

    /**
     * Runs the body with {@code Essence.TESTING} off and exactly these nodes granted to the player. TESTING denies
     * every node whatever attachments the mock player holds, so the allowed path has to leave it off; the
     * attachments are removed afterwards so no case inherits another's node.
     */
    private static void asPermitted(final PlayerMock player, final PermittedRun body, final String... nodes) throws Exception {
        final PermissionAttachment[] attachments = new PermissionAttachment[nodes.length];
        for (int i = 0; i < nodes.length; i++) {
            attachments[i] = player.addAttachment(ess, nodes[i], true);
        }
        try {
            Essence.TESTING = false;
            body.run();
        } finally {
            Essence.TESTING = true;
            for (final PermissionAttachment attachment : attachments) {
                attachment.remove();
            }
        }
    }

    private static void claim(final PlayerMock player, final String... args) throws Exception {
        kit.run(server, ess.getUser(player), "kit", args);
    }

    private static int count(final PlayerMock player, final Material material) {
        int total = 0;
        for (final ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    /** Fills the storage slots, and the offhand slot {@code Inventories} also counts as free space. */
    private static void fillInventory(final PlayerMock player, final int filledStorageSlots) {
        for (int slot = 0; slot < filledStorageSlots; slot++) {
            player.getInventory().setItem(slot, new ItemStack(Material.DIRT, 64));
        }
        player.getInventory().setItem(OFFHAND_SLOT, new ItemStack(Material.DIRT, 64));
    }

    private static List<Item> droppedItems() {
        final List<Item> items = new ArrayList<>();
        for (final Entity entity : world.getEntities()) {
            if (entity instanceof Item) {
                items.add((Item) entity);
            }
        }
        return items;
    }

    private static void clearDroppedItems() {
        for (final Item item : droppedItems()) {
            item.remove();
        }
    }

    private static String readKitsYml() throws IOException {
        final File file = new File(ess.getDataFolder(), "kits.yml");
        final StringBuilder builder = new StringBuilder();
        for (final String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    private static String collectMessages(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard whatever the join flow queued
        }
    }

    /**
     * A kit the disk refuses has not been created. Before this, {@code Kits#addKit} rebuilt the store from a config
     * the disk had not accepted and queued the write behind a seam that only logs a refusal, so `/createkit` answered
     * "Created kit" over a kit the next start dropped.
     *
     * <p>The refusal is the disk's, not a stub: the plugin's data folder is made read-only for the command and put
     * back afterwards.</p>
     */
    @Test
    public void createKitRefusesAKitTheFileWouldNotKeep() throws Exception {
        final PlayerMock player = newPlayer("createRefused");
        player.getInventory().setItem(0, new ItemStack(Material.STONE, 1));
        final Commandcreatekit createkit = new Commandcreatekit();
        createkit.setEssence(ess);

        final File folder = ess.getDataFolder();
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(folder.toPath());
        try {
            Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"));
            assertThrows(TranslatableException.class,
                    () -> createkit.run(server, ess.getUser(player), "createkit", new String[]{"refused", "0"}),
                    "/createkit answered as though it had created a kit that kits.yml could not hold");
        } finally {
            Files.setPosixFilePermissions(folder.toPath(), original);
        }

        assertNull(ess.getKits().getKit("refused"),
                "a kit the disk refused is served by the store, so /kit hands it out until a restart silently drops it");
    }

    /**
     * A kit the file will not let go has not been deleted. {@code Kits#removeKitIfPresent} cleared the configured key,
     * queued a write that only logs a refusal, then rebuilt the store from the config it had just changed, so the kit
     * left {@code /kit} while {@code kits.yml} still declared it: a restart brought it back and {@code /createkit}
     * would build it again in the meantime.
     *
     * <p>The refusal is real rather than stubbed: {@code kits.yml} is replaced by a directory, so no writer can put
     * bytes at that path. A read-only data folder is not enough - the file already exists, so an in-place write
     * succeeds however the directory is permissioned.</p>
     *
     * <p>The store is called directly rather than through {@code /delkit}: with {@code kits.yml} unreadable the
     * command's own name lookup answers {@code kitNotFound}, which is a refusal for the wrong reason and would let
     * the case pass on the unfixed store.</p>
     */
    @Test
    public void removeKitIfPresentRefusesAKitTheFileWouldNotLetGo() throws Exception {
        final List<String> items = new ArrayList<>();
        items.add("stone 1");
        ess.getKits().addKit("refuseddelete", items, 0L);
        assertNotNull(ess.getKits().getKit("refuseddelete"),
                "the fixture's kit did not reach the store, so the refusal below proves nothing");

        final File kitsYml = new File(ess.getDataFolder(), "kits.yml");
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!kitsYml.exists() || kitsYml.delete(),
                "kits.yml could not be cleared to stand a directory in for it: " + kitsYml);
        assertTrue(kitsYml.mkdirs(), "a directory could not be created where kits.yml was: " + kitsYml);
        try {
            assertThrows(IllegalStateException.class,
                    () -> ess.getKits().removeKitIfPresent("refuseddelete"),
                    "Kits#removeKitIfPresent answered as though it had removed a kit kits.yml would not let go of");
        } finally {
            assertTrue(kitsYml.delete(),
                    "the directory standing in for kits.yml could not be removed, so the rest of the class would run "
                            + "on a store it cannot write: " + kitsYml);
        }

        assertNotNull(ess.getKits().getKit("refuseddelete"),
                "a kit the file refused to drop is gone from the store, so /kit cannot hand it out until the next "
                        + "restart silently brings it back");
    }

    @Test
    public void aClaimHandsOutEveryItemTheKitDeclares() throws Exception {
        final PlayerMock player = newPlayer("kitclaimer");

        asPermitted(player, () -> claim(player, "starter"), "essence.kits.starter");

        assertEquals(1, count(player, Material.STONE_SWORD),
                "the claim handed out no sword: if Kit#expandItems stopped adding a plain item from its list to itemList (or Commandkit#giveKits stopped calling expandItems), the kit is partial");
        assertEquals(1, count(player, Material.STONE_PICKAXE),
                "the claim dropped the second item of the kit: if Kit#expandItems short-circuited after the first entry, a two-item kit arrives half-full");
        assertEquals(16, count(player, Material.STONE),
                "the claim dropped the stack amount: if Kit#expandItems stopped passing Integer.parseInt(parts[1]) from 'stone 16' to IItemDb#get, the declared quantity is lost");
        assertTrue(ess.getUser(player).getKitTimestamp("starter") > 0L,
                "the claim handed out the items without recording when it happened: if Commandkit#giveKits stopped calling Kit#setTime after expandItems, the cooldown never starts");
    }

    @Test
    public void aClaimWithoutTheKitNodeIsRefused() {
        final PlayerMock player = newPlayer("kitoutsider");
        final User user = ess.getUser(player);

        final TranslatableException failure = assertThrows(TranslatableException.class, () -> claim(player, "starter"),
                "a sender without essence.kits.starter got past the gate: if Kit#checkPerms stopped being called in Commandkit#giveKits, every kit is free");
        assertEquals("noKitPermission", failure.getTlKey(),
                "the refusal for a missing kit node is no longer the kit permission message: if Kit#checkPerms threw a different key, the sender is not told which node to ask for");
        assertEquals(0, count(player, Material.STONE_SWORD),
                "items were handed out to a player without the kit node: if Commandkit#giveKits moved expandItems ahead of checkPerms, the permission no longer gates the giveaway");
        assertEquals(0L, user.getKitTimestamp("starter"),
                "the refused claim still started the cooldown: if giveKits wrote the timestamp before checkPerms, a player without the node is locked out after one try");
    }

    @Test
    public void anotherKitsNodeDoesNotUnlockThisKit() throws Exception {
        final PlayerMock player = newPlayer("kitviponly");

        asPermitted(player, () -> {
            final TranslatableException failure = assertThrows(TranslatableException.class, () -> claim(player, "starter"),
                    "holding essence.kits.vip unlocked the starter kit: if Kit#checkPerms checked one shared 'essence.kits' node instead of 'essence.kits.<kit>', every kit shares a single permission");
            assertEquals("noKitPermission", failure.getTlKey(), "the refusal for the wrong kit node is not the kit permission message");
        }, "essence.kits.vip");

        assertEquals(0, count(player, Material.STONE_SWORD),
                "the starter kit was handed out to a holder of the vip node: if the per-kit node lost its kit name (or giveKits passed the first kit's name to every check), permissions cross over between kits");
    }

    @Test
    public void aSecondClaimInsideTheCooldownIsRefusedAndAllowedAgainAfterIt() throws Exception {
        final PlayerMock player = newPlayer("kitcooldown");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            claim(player, "starter");
            assertThrows(NoChargeException.class, () -> claim(player, "starter"),
                    "a second claim straight after the first was allowed: if Kit#getNextUse stopped returning delayTime when it is still in the future (or Commandkit#giveKits stopped calling checkDelay), the per-kit delay does nothing");
        }, "essence.kits.starter");

        assertEquals(1, count(player, Material.STONE_SWORD),
                "the refused second claim still handed out a kit: if expandItems ran before checkDelay in giveKits, the cooldown is cosmetic");
        assertEquals(16, count(player, Material.STONE),
                "the refused second claim still handed out the stone: the cooldown has to stop the whole kit, not just its first entry");

        // Drive the clock: getKitTimestamp is what getNextUse compares against, so an old timestamp is a claim
        // that happened an hour and a second ago.
        final long longAgo = System.currentTimeMillis() - HOUR_MS - 1000L;
        user.setKitTimestamp("starter", longAgo);
        asPermitted(player, () -> claim(player, "starter"), "essence.kits.starter");

        assertEquals(2, count(player, Material.STONE_SWORD),
                "the claim after the delay elapsed was refused: if Kit#getNextUse stopped returning 0 when delayTime is in the past (a flipped delayTime.before(now)), the cooldown never expires");
        assertEquals(32, count(player, Material.STONE),
                "the claim after the delay elapsed handed out a partial kit: the second claim has to deliver the same items as the first");
        assertTrue(user.getKitTimestamp("starter") > longAgo,
            "the allowed claim did not move the timestamp forward: if Kit#setTime wrote nothing, the cooldown restarts from the old value and the next claim is wrong");
    }

    @Test
    public void aCooldownNodeOverridesTheConfiguredDelay() throws Exception {
        final PlayerMock player = newPlayer("kitcooldownnode");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            claim(player, "starter");
            final long nextUse = new Kit("starter", ess).getNextUse(user);
            final long wait = nextUse - System.currentTimeMillis();
            assertTrue(wait > 20000L && wait <= 32000L,
                "essence.kits.cooldown.30 did not replace the kit's configured 3600-second delay with 30 seconds; "
                    + "the computed wait was " + wait + " ms");
        }, "essence.kits.starter", "essence.kits.cooldown.30");
    }

    @Test
    public void theRefusalNamesTheOverriddenWait() throws Exception {
        final PlayerMock player = newPlayer("kitcooldownmessage");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            claim(player, "starter");
            drainMessages(player);
            assertThrows(NoChargeException.class, () -> claim(player, "starter"),
                "a second claim inside the overridden cooldown was allowed");
            final String message = collectMessages(player);
            assertTrue(message.contains("30s"),
                "the cooldown refusal did not name the overridden 30s wait; it said: " + message);
            assertFalse(message.contains("1h"),
                "the cooldown refusal still named the configured hour instead of the override; it said: " + message);
        }, "essence.kits.starter", "essence.kits.cooldown.30");
    }

    @Test
    public void theLowestCooldownNodeWins() throws Exception {
        final PlayerMock player = newPlayer("kitcooldownlowest");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            claim(player, "starter");
            final long wait = new Kit("starter", ess).getNextUse(user) - System.currentTimeMillis();
            assertTrue(wait > 10000L && wait <= 17000L,
                "holding essence.kits.cooldown.60 and essence.kits.cooldown.15 waited longer than 15 seconds; the "
                    + "computed wait was " + wait + " ms");
        }, "essence.kits.starter", "essence.kits.cooldown.60", "essence.kits.cooldown.15");
    }

    @Test
    public void aZeroCooldownNodeAllowsAnImmediateSecondClaim() throws Exception {
        final PlayerMock player = newPlayer("kitcooldownzero");

        asPermitted(player, () -> {
            claim(player, "starter");
            claim(player, "starter");
        }, "essence.kits.starter", "essence.kits.cooldown.0");

        assertEquals(2, count(player, Material.STONE_SWORD),
            "essence.kits.cooldown.0 still refused the second claim, so a zero-second override does not clear the wait");
    }

    @Test
    public void theNewCooldownBypassNodeIgnoresTheDelay() throws Exception {
        final PlayerMock player = newPlayer("kitcooldownbypass");

        asPermitted(player, () -> {
            claim(player, "starter");
            claim(player, "starter");
        }, "essence.kits.starter", "essence.kits.cooldown.bypass");

        assertEquals(2, count(player, Material.STONE_SWORD),
            "essence.kits.cooldown.bypass still refused the second claim");
    }

    @Test
    public void aNonNumericCooldownNodeIsIgnored() throws Exception {
        final PlayerMock player = newPlayer("kitcooldowninvalid");

        asPermitted(player, () -> {
            claim(player, "starter");
            assertThrows(NoChargeException.class, () -> claim(player, "starter"),
                "essence.kits.cooldown.soon removed the configured cooldown even though it is not a number");
        }, "essence.kits.starter", "essence.kits.cooldown.soon");
    }

    @Test
    public void aCooldownNodeDoesNotTurnAOneTimeKitIntoARepeatableOne() throws Exception {
        final PlayerMock player = newPlayer("kitcooldownoneshot");

        asPermitted(player, () -> {
            claim(player, "oneshot");
            assertThrows(NoChargeException.class, () -> claim(player, "oneshot"),
                "essence.kits.cooldown.0 turned a one-time kit into a repeatable kit");
        }, "essence.kits.oneshot", "essence.kits.cooldown.0");

        assertEquals(1, count(player, Material.APPLE),
            "the second claim of a one-time kit still handed out an apple under a cooldown override");
    }

    @Test
    public void aOneTimeKitStaysRefusedHoweverMuchTimePasses() throws Exception {
        final PlayerMock player = newPlayer("kitoneshot");
        final User user = ess.getUser(player);

        asPermitted(player, () -> claim(player, "oneshot"), "essence.kits.oneshot");
        assertEquals(1, count(player, Material.APPLE),
                "the one-time kit handed out nothing on its first claim: if Kit#getNextUse read a delay of -1 as a cooldown in the past, even the first claim is refused");

        user.setKitTimestamp("oneshot", System.currentTimeMillis() - 365L * 24L * HOUR_MS);
        asPermitted(player, () -> assertThrows(NoChargeException.class, () -> claim(player, "oneshot"),
                "a kit with delay -1 was claimed a second time a year later: if the delay < 0 branch of Kit#getNextUse stopped returning -1, 'one-time' kits become ordinary cooldown kits"),
            "essence.kits.oneshot");

        assertEquals(1, count(player, Material.APPLE),
                "the refused second claim of the one-time kit still handed out an apple: the -1 branch has to stop the claim before expandItems runs");
    }

    @Test
    public void aKitRemovedFromTheConfigIsRefusedAsNotFound() throws Exception {
        ess.getKits().removeKit("starter");
        assertFalse(ess.getKits().getKitKeys().contains("starter"),
                "the kit store still lists the removed kit, so this case is not testing what it says");

        final PlayerMock player = newPlayer("kitremoved");
        final TranslatableException failure = assertThrows(TranslatableException.class, () -> claim(player, "starter"),
                "a kit that is no longer configured crashed the claim instead of being refused: if Kit's constructor stopped throwing kitNotFound for a null kit map entry, the command hits a NullPointerException");
        assertEquals("kitNotFound", failure.getTlKey(),
                "the removed kit is refused with the wrong message: if Commandkit#giveKits stopped constructing Kit (which owns the kitNotFound refusal) and read Kits#getKit directly, the sender gets no usable error");
        assertEquals(0, count(player, Material.STONE_SWORD),
                "the removed kit still handed out items: if Kit#expandItems read the kit map instead of throwing when the kit is gone, a deleted kit is still claimable");
    }

    /**
     * A kit whose key holds a dot is listed like any other, so the name the list shows must be a name
     * {@code /kit} and {@code /delkit} accept. {@code Kits#getKit} rewrote '.' and '/' in the argument while
     * the loaded keys kept the file's spelling, so the kit was advertised by {@code /kit} and then not found.
     */
    @Test
    public void aKitKeyWithADotIsClaimableAndRemovableUnderTheNameItIsListed() throws Exception {
        final PlayerMock player = newPlayer("kitdotted");
        writeKitsYml("kits:\n"
            + "  starter.pvp:\n"
            + "    delay: 0\n"
            + "    items:\n"
            + "    - stonesword 1\n");
        ess.getKits().reloadConfig();

        final String listed = ess.getKits().listKits(ess, null).trim();
        assertFalse(listed.isEmpty(), "a kit declared with a dot is not listed at all: " + listed);
        final String shown = listed.split(" ")[0].toLowerCase(java.util.Locale.ENGLISH);

        asPermitted(player, () -> claim(player, shown), "essence.kits." + shown);

        assertEquals(1, count(player, Material.STONE_SWORD),
                "the kit the list showed as '" + shown + "' was not handed out: /kit looked it up under a"
                        + " different spelling than the store holds it");

        asPermitted(player, () -> delkit.run(server, ess.getUser(player), "delkit", new String[]{shown}),
            "essence.kits." + shown);

        assertFalse(ess.getKits().getKitKeys().contains(shown),
            "the kit survived /delkit " + shown + ": the removal matched the configured key against a"
                + " normalised one and let the delete write nothing");
        assertFalse(readKitsYml().contains("starter.pvp"),
            "the dotted kit is still in kits.yml, so it returns on the next restart; file was: " + readKitsYml());
    }

    @Test
    public void aMixedCaseKitKeyIsRemovedFromMemoryAndFromDisk() throws Exception {
        final PlayerMock player = newPlayer("kitdeleter");

        asPermitted(player, () -> delkit.run(server, ess.getUser(player), "delkit", new String[]{"starter"}),
            "essence.kits.starter");

        assertFalse(ess.getKits().getKitKeys().contains("starter"),
            "the configured 'Starter' kit is still claimable after /delkit: if Kits#removeKit removes the lowercased path 'kits.starter', Configurate resolves a virtual node, removes nothing and the kit survives");
        final String written = readKitsYml();
        assertFalse(written.contains("Starter:"),
            "/delkit reported success while kits.yml still declares the kit, so it returns on the next restart: the delete has to remove the key as it is spelled in the file; file was: " + written);
        assertTrue(written.contains("vip:"),
            "the delete removed a kit that was not named: only the matching key may go; file was: " + written);
        assertTrue(collectMessages(player).contains("removed"),
            "the sender was not told the kit was removed: if Commanddelkit stopped sending deleteKit on a successful removal, there is no way to tell success from a silent failure");
    }

    @Test
    public void aKitNameThatIsNotConfiguredIsRefusedAndRemovesNothing() throws Exception {
        final PlayerMock player = newPlayer("kitdeleterunknown");

        final TranslatableException failure = assertThrows(TranslatableException.class,
            () -> asPermitted(player, () -> delkit.run(server, ess.getUser(player), "delkit", new String[]{"nosuchkit"}),
                "essence.kits.nosuchkit"),
            "deleting a kit that is not configured did not fail: if Commanddelkit trusted matchKit and skipped the Kit construction that owns the kitNotFound refusal, a typo is reported as a successful delete");
        assertEquals("kitNotFound", failure.getTlKey(),
            "the unknown kit is refused with the wrong message: the sender has to learn that the name is not a kit");
        assertFalse(collectMessages(player).contains("removed"),
            "the sender was told a kit was removed when the name matched nothing: deleteKit must only follow an actual removal");
        assertTrue(ess.getKits().getKitKeys().contains("starter"),
            "the refused delete removed an unrelated kit from memory");
        assertTrue(readKitsYml().contains("Starter:"),
            "the refused delete rewrote kits.yml even though it removed nothing");
    }

    @Test
    public void aLowercaseKitKeyIsStillRemovedFromMemoryAndFromDisk() throws Exception {
        final PlayerMock player = newPlayer("kitdeleterlower");

        asPermitted(player, () -> delkit.run(server, ess.getUser(player), "delkit", new String[]{"Vip"}),
            "essence.kits.vip");

        assertFalse(ess.getKits().getKitKeys().contains("vip"),
            "a kit whose key is already lowercase survived /delkit: the case-insensitive lookup has to keep the ordinary spelling working");
        final String written = readKitsYml();
        assertFalse(written.contains("vip:"),
            "a lowercase kit was removed from memory but not from kits.yml, so it returns on the next restart; file was: " + written);
        assertTrue(written.contains("Starter:"),
            "the delete removed a differently-cased kit alongside the named one; file was: " + written);
        assertTrue(collectMessages(player).contains("removed"),
            "the sender was not told the lowercase kit was removed");
    }

    @Test
    public void theListingNamesTheKitsTheSenderMayClaim() throws Exception {
        final PlayerMock player = newPlayer("kitlister");

        asPermitted(player, () -> assertThrows(NoChargeException.class,
                () -> kit.run(server, ess.getUser(player), "kit", new String[0])), "essence.kits.starter");

        final String messages = collectMessages(player);
        assertTrue(messages.contains("Starter"),
                "the listing omitted the kit the sender is allowed to claim: if Kits#listKits stopped appending a kit whose essence.kits.<kit> node the user holds, /kit shows an empty list to a permitted player; messages were: " + messages);
        assertFalse(messages.contains("Vip"),
                "the listing advertised a kit the sender may not claim: if Kits#listKits stopped checking essence.kits.<kit>, /kit names every kit on the server and the permission looks optional; messages were: " + messages);
    }

    @Test
    public void theListingIsEmptyForASenderWithoutAnyKitNode() {
        final PlayerMock player = newPlayer("kitnobody");

        assertThrows(NoChargeException.class, () -> kit.run(server, ess.getUser(player), "kit", new String[0]),
                "the listing command no longer stops after printing, which is how it avoids charging for a bare /kit");

        final String messages = collectMessages(player);
        assertTrue(messages.contains("no kits available"),
                "a sender with no kit permission got the 'no kits' notice missing: if Commandkit#run stopped choosing noKits when the filtered list is empty, a player without nodes is shown an empty 'Kits:' header; messages were: " + messages);
        assertFalse(messages.contains("Starter"),
                "/kit named a kit the sender cannot claim, so the filter in Kits#listKits is gone; messages were: " + messages);
    }

    @Test
    public void kitResetMakesAClaimRefusedOnCooldownPossibleAgain() throws Exception {
        final PlayerMock player = newPlayer("kitresetter");
        final User user = ess.getUser(player);

        asPermitted(player, () -> {
            claim(player, "starter");
            assertThrows(NoChargeException.class, () -> claim(player, "starter"),
                    "the cooldown did not refuse the second claim, so the reset below would prove nothing");
        }, "essence.kits.starter");

        kitreset.run(server, user, "kitreset", new String[]{"Starter"});
        assertEquals(0L, user.getKitTimestamp("starter"),
                "/kitreset left the stored timestamp in place: if Commandkitreset#run stopped calling setKitTimestamp(kitName, 0), the command reports a reset it did not do");

        asPermitted(player, () -> claim(player, "starter"), "essence.kits.starter");

        assertEquals(2, count(player, Material.STONE_SWORD),
                "the claim after /kitreset was still refused: if Commandkitreset wrote a different key than Kit#getNextUse reads (any casing difference), the cooldown survives a reset that claims to have cleared it");
        assertEquals(32, count(player, Material.STONE),
                "the post-reset claim delivered less than a full kit: the reset has to reopen the same claim path, not a partial one");
    }

    @Test
    public void aFullInventoryRefusesTheKitInsteadOfLosingIt() throws Exception {
        final PlayerMock player = newPlayer("kitfullinv");
        fillInventory(player, STORAGE_SIZE);
        final User user = ess.getUser(player);

        asPermitted(player, () -> claim(player, "starter"), "essence.kits.starter");

        final String messages = collectMessages(player);
        assertTrue(messages.contains("not enough room"),
                "a claim into a full inventory was not refused with the no-room message: if Kit#expandItems stopped consulting Inventories#hasSpace (or the isDropItemsIfFull guard flipped), the items go nowhere and the sender is never told; messages were: " + messages);
        assertEquals(0, count(player, Material.STONE_SWORD),
                "the kit was added to a full inventory, which means later slots were overwritten: if the addItem call no longer returned its leftovers, player items disappear");
        assertEquals(0, count(player, Material.STONE),
                "the kit's stack landed in a full inventory: the refusal has to happen before any item is added");
        assertEquals(0L, user.getKitTimestamp("starter"),
                "the refused claim still started the cooldown: if giveKits set the timestamp even when expandItems returned false, a full inventory costs the player their cooldown");
        assertTrue(droppedItems().isEmpty(),
                "items were dropped while drop-items-if-full is false: if the spill loop stopped being guarded by that setting, /kit drops kits for players who asked for the refusal");
    }

    @Test
    public void aNearlyFullInventoryIsRefusedWhenTheKitNeedsMoreSlotsThanAreFree() throws Exception {
        final PlayerMock player = newPlayer("kitnearlyfull");
        fillInventory(player, STORAGE_SIZE - 1);

        asPermitted(player, () -> claim(player, "starter"), "essence.kits.starter");

        final String messages = collectMessages(player);
        assertTrue(messages.contains("not enough room"),
                "a two-item kit was not refused with one free slot: if Inventories#hasSpace stopped counting every item in the kit and only checked that one slot was free, the second item is lost by the claim; messages were: " + messages);
        assertEquals(0, count(player, Material.STONE_SWORD),
                "part of the kit was added to the one free slot while the rest was dropped: if the hasSpace guard was skipped for a nearly full inventory, the claim is all-or-nothing broken and items are silently lost");
        assertEquals(0, count(player, Material.STONE_PICKAXE),
                "the second item of the kit was placed over an existing stack: if addItem's leftover map was ignored for the non-drop path, a full inventory overwrites player items");
        assertEquals(0L, ess.getUser(player).getKitTimestamp("starter"),
                "the refused claim still started the cooldown: a refusal has to leave the kit claimable once there is room");
    }

    @Test
    public void dropItemsIfFullSendsTheWholeKitToTheFloor() throws Exception {
        setDropItemsIfFull(true);
        final PlayerMock player = newPlayer("kitdrop");
        fillInventory(player, STORAGE_SIZE);

        asPermitted(player, () -> claim(player, "starter"), "essence.kits.starter");

        final String messages = collectMessages(player);
        assertTrue(messages.contains("on the floor"),
                "a claim into a full inventory with drop-items-if-full on did not tell the sender the kit was dropped: if the spew branch stopped sending kitInvFull, the player has no idea where the kit went; messages were: " + messages);

        final List<Item> dropped = droppedItems();
        assertEquals(3, dropped.size(),
                "the dropped kit does not have one entity per declared item: if the leftover loop dropped only the first entry, the rest of the kit is swallowed; dropped: " + describe(dropped));
        assertTrue(containsMaterial(dropped, Material.STONE_SWORD) && containsMaterial(dropped, Material.STONE_PICKAXE) && containsMaterial(dropped, Material.STONE),
                "an item of the kit is missing from the floor: the spill loop has to drop every leftover stack, not just some; dropped: " + describe(dropped));
        assertEquals(16, amountOf(dropped, Material.STONE),
                "the dropped stack lost its declared quantity: if the spill loop set the amount from the max stack size instead of the leftover, players receive less than the kit says");
        assertTrue(ess.getUser(player).getKitTimestamp("starter") > 0L,
                "the dropped claim did not start the cooldown: if giveKits skipped setTime when expandItems spilled the kit, a full inventory gives a free kit every time");
    }

    private static boolean containsMaterial(final List<Item> items, final Material material) {
        for (final Item item : items) {
            if (item.getItemStack().getType() == material) {
                return true;
            }
        }
        return false;
    }

    private static int amountOf(final List<Item> items, final Material material) {
        int total = 0;
        for (final Item item : items) {
            if (item.getItemStack().getType() == material) {
                total += item.getItemStack().getAmount();
            }
        }
        return total;
    }

    private static String describe(final List<Item> items) {
        final List<String> described = new ArrayList<>();
        for (final Item item : items) {
            described.add(item.getItemStack().getType() + " x" + item.getItemStack().getAmount());
        }
        return described.toString();
    }
}
