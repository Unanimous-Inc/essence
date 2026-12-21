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
package dev.essence.core.migration;

import dev.essence.core.Essence;
import dev.essence.core.Settings;
import dev.essence.core.User;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.ConsoleCommandSenderMock;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the one-step import an EssentialsX operator is given: a dry run that counts, a real run that lands the data,
 * and a second run that changes nothing.
 *
 * <p>The fixture is shaped the way an EssentialsX install writes its own files - {@code config.yml} with EssentialsX's
 * keys, {@code userdata/<uuid>.yml} with a home map, a balance, a nickname, mail and a jail cell, {@code warps/},
 * {@code kits.yml}, {@code jail.yml} and {@code worth.yml} - and every assertion reads the data back through the door
 * the game uses: {@code ess.getUser(uuid)}, {@code ess.getWarps()}, {@code ess.getKits()}, {@code ess.getJails()},
 * {@code ess.getWorth()} and the live settings node. A file that appeared on disk but that no command could see would
 * pass a check on the file and fail this one.</p>
 *
 * <p>The case is driven through {@code /essence migrate essentials} as the console, because that is what an operator
 * runs; the counts it asserts are the sentences the sender is shown. It also pins the two promises the command makes
 * beyond moving bytes: the dry run writes nothing at all, and the second real run leaves every file byte-identical
 * (a value Essence already holds is never rewritten, so a repeated import cannot churn a server's data).</p>
 */
public class EssentialsMigrationTest {

    /** A player UUID shaped the way a real account's is, so the fixture file name is the one EssentialsX writes. */
    private static final UUID PLAYER = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5");

    private static final String CONFIG = String.join("\n",
            "# EssentialsX-shaped config: two keys Essence also reads, one it has no setting for.",
            "ops-name-color: '4'",
            "nickname-prefix: '&'",
            "max-nick-length: 20",
            "sethome-multiple:",
            "  default: 5",
            "an-essentialsx-key-essence-does-not-read: true",
            "");

    private static final String USERDATA = String.join("\n",
            "teleportenabled: false",
            "homes:",
            "  home:",
            "    world: testWorld",
            "    world-name: testWorld",
            "    x: 10.0",
            "    y: 64.0",
            "    z: -20.0",
            "    yaw: 90.0",
            "    pitch: 0.0",
            "  nether:",
            "    world: testWorld",
            "    world-name: testWorld",
            "    x: -8.0",
            "    y: 70.0",
            "    z: 4.0",
            "    yaw: 0.0",
            "    pitch: 0.0",
            "money: '2500.5'",
            "last-account-name: Notch",
            "nickname: '&6Notchy'",
            "jailed: true",
            "jail: default",
            "muted: true",
            "mail:",
            "  - legacy: true",
            "    read: false",
            "    message: welcome back",
            "");

    private static final String WARPS = String.join("\n",
            "name: spawn",
            "world: testWorld",
            "world-name: testWorld",
            "x: 0.5",
            "y: 70.0",
            "z: 0.5",
            "yaw: 0.0",
            "pitch: 0.0",
            "lastowner: " + PLAYER,
            "");

    private static final String SPAWNS = String.join("\n",
            "spawns:",
            "  default: testWorld,0.5,70.0,0.5,0.0,0.0",
            "  pvp: testWorld,10.0,80.0,-10.0,90.0,0.0",
            "  nowhere: aWorldThisServerDoesNotHave,1.0,2.0,3.0,0.0,0.0",
            "");

    private static final String ITEMS = String.join("\n",
            "staffsword,DIAMOND_SWORD",
            "stonepick,STONE_PICKAXE",
            "");

    private static final String MOTD = String.join("\n",
            "&6Welcome to the server, {PLAYER}&7!",
            "&7Read &f/rules&7 before you start.",
            "");

    private static final String RULES = String.join("\n",
            "&e1.&7 Be decent to each other.",
            "&e2.&7 No griefing.",
            "");

    private static final String MOTD_ADMIN = String.join("\n",
            "&cStaff notice: the backup runs at 04:00.",
            "");

    private static final String KITS = String.join("\n",
            "kits:",
            "  starter:",
            "    delay: 60",
            "    items:",
            "      - stonesword 1",
            "      - /broadcast {USERNAME} has the starter kit",
            "");

    private static final String JAILS = String.join("\n",
            "jails:",
            "  default:",
            "    world: testWorld",
            "    world-name: testWorld",
            "    x: 1.0",
            "    y: 65.0",
            "    z: 1.0",
            "    yaw: 0.0",
            "    pitch: 0.0",
            "");

    private static final String WORTH = String.join("\n",
            "worth:",
            "  diamond: 100.0",
            "");

    private static Essence ess;
    private static ServerMock server;
    private static World world;

    @BeforeAll
    public static void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("testWorld");
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterAll
    public static void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void anEssentialsXFolderImportsOnceAndASecondRunChangesNothing(@TempDir final Path folder) throws Exception {
        final File source = folder.resolve("Essentials").toFile();
        this.writeFixture(source);
        // A page this build writes for itself would turn the text import into a refusal about a file the case did not
        // create, so the fixture owns the pages it asserts on.
        for (final String page : new String[] {"motd.txt", "rules.txt", "motd_admin.txt", "notes.txt", "items.csv"}) {
            Files.deleteIfExists(new File(ess.getDataFolder(), page).toPath());
        }

        final File userFile = new File(new File(ess.getDataFolder(), "userdata"), PLAYER + ".yml");
        assertFalse(userFile.isFile(), "the fixture data folder is already inside Essence's, so the case would "
                + "prove nothing");

        final List<String> dry = this.migrate(source, true);
        assertTrue(this.text(dry).contains("dry run: nothing will be written"),
                "the dry run does not say that it writes nothing, so an operator cannot tell it apart from a real "
                        + "run: " + this.text(dry));
        assertFalse(userFile.isFile(), "the dry run created a player record: " + this.text(dry));
        assertFalse(new File(ess.getDataFolder(), "migration-report.txt").isFile(),
                "the dry run wrote its report, so the dry run is not a dry run");
        assertNull(ess.getKits().getKit("starter"), "the dry run copied a kit into the live store");
        assertTrue(ess.getWarps().getList().isEmpty(), "the dry run copied a warp into the live store");
        assertEquals(16, ((Settings) ess.getSettings()).getConfig().getInt("max-nick-length", -1),
                "the dry run changed a setting: it must count the change and write none of it");

        final List<String> real = this.migrate(source, false);
        final String said = this.text(real);
        assertNotNull(ess.getKits().getKit("starter"), "the kit the EssentialsX folder defines is not served: " + said);
        assertEquals(60, ((Number) ess.getKits().getKit("starter").get("delay")).intValue(),
                "the kit arrived without its cooldown: " + said);
        assertTrue(ess.getWarps().getList().contains("spawn"), "the warp is not served: " + said);
        final Location groupSpawn = ess.getWarps().getWarp("pvp");
        assertNotNull(groupSpawn, "the group spawn the EssentialsX folder defines is not served as a warp, so /spawn "
                + "for that group lands wherever the world spawn happens to be: " + said);
        assertEquals("testWorld", groupSpawn.getWorld().getName(), "the group spawn is in the wrong world");
        assertEquals(10.0, groupSpawn.getX(), 0.0001, "the group spawn's x did not survive the import");
        assertEquals(80.0, groupSpawn.getY(), 0.0001, "the group spawn's y did not survive the import");
        assertEquals(-10.0, groupSpawn.getZ(), 0.0001, "the group spawn's z did not survive the import");
        assertEquals(90.0f, groupSpawn.getYaw(), 0.0001, "the group spawn's yaw did not survive the import");
        final File importedMotd = new File(ess.getDataFolder(), "motd.txt");
        assertTrue(importedMotd.isFile(), "the welcome text the EssentialsX folder holds is not beside the data, so "
                + "players are greeted with the bundled page instead of the server's own: " + said);
        assertEquals(MOTD, new String(Files.readAllBytes(importedMotd.toPath()), StandardCharsets.UTF_8),
                "the welcome text arrived altered");
        assertTrue(new File(ess.getDataFolder(), "motd_admin.txt").isFile(),
                "a page written for one audience was left behind: " + said);
        assertFalse(new File(ess.getDataFolder(), "notes.txt").isFile(),
                "a text file that is not one of this build's pages was copied into the data folder");
        final File importedItems = new File(ess.getDataFolder(), "items.csv");
        assertTrue(importedItems.isFile(), "the item names the EssentialsX folder defines are not beside the data, so "
                + "/give staffsword answers with no such item: " + said);
        assertEquals(ITEMS, new String(Files.readAllBytes(importedItems.toPath()), StandardCharsets.UTF_8),
                "the item names arrived altered");
        assertTrue(said.contains("items.csv: 1 created, 0 updated, 0 unchanged, 0 refused"),
                "the sender is not shown what the item-name import did: " + said);
        assertTrue(said.contains("text: 3 created, 0 updated, 0 unchanged, 1 refused"),
                "the sender is not shown what the text import did: " + said);
        assertTrue(said.contains("spawn.yml: 1 created, 0 updated, 1 unchanged, 1 refused"),
                "the sender is not shown what the spawn import did, so a spawn that was left behind reads as one that "
                        + "was carried over: " + said);
        assertTrue(said.contains("nowhere"),
                "the spawn for a world this server does not have was dropped without being named: " + said);
        assertEquals("testWorld", ess.getJails().getJailWorld("default"), "the jail cell is not served: " + said);
        assertEquals(0, new BigDecimal("100.0").compareTo(ess.getWorth().getPrice(ess, new ItemStack(Material.DIAMOND))),
                "the item price is not served: " + said);
        assertEquals(20, ((Settings) ess.getSettings()).getConfig().getInt("max-nick-length", -1),
                "the setting the import carried over is not what the live config reads: " + said);

        final User user = ess.getUser(PLAYER);
        assertNotNull(user, "the imported player has no record: " + said);
        assertEquals(Arrays.asList("home", "nether"), sorted(user.getHomes()),
                "the imported homes are not served: " + said);
        final Location home = user.getHome("home");
        assertNotNull(home, "the imported home does not resolve to a location: " + said);
        assertEquals("testWorld", home.getWorld().getName(), "the home is in the wrong world");
        assertEquals(10.0, home.getX(), 0.0001, "the home's x did not survive the import");
        assertEquals(64.0, home.getY(), 0.0001, "the home's y did not survive the import");
        assertEquals(-20.0, home.getZ(), 0.0001, "the home's z did not survive the import");
        assertEquals(0, new BigDecimal("2500.5").compareTo(user.getMoney()), "the balance did not survive the import");
        assertEquals("&6Notchy", user.getNickname(), "the nickname did not survive the import");
        assertTrue(user.isJailed(), "the jail state did not survive the import");
        assertTrue(user.isMuted(), "the mute did not survive the import");
        assertEquals(Arrays.asList("welcome back"), user.getMails(), "the mail did not survive the import");
        assertNotNull(ess.getUsers().getUser("Notch"),
                "the last-known name is not resolvable after the import, so /pay Notch cannot find their record");

        assertTrue(this.text(real).contains("kits: 1 created, 0 updated, 0 unchanged, 0 refused"),
                "the sender is not shown what the kit import did: " + said);
        assertTrue(said.contains("an-essentialsx-key-essence-does-not-read"),
                "a value with no home in Essence was dropped without being named: " + said);
        final File report = new File(ess.getDataFolder(), "migration-report.txt");
        assertTrue(report.isFile(), "the real run wrote no report, so the refused values cannot be read later");
        final String listed = new String(Files.readAllBytes(report.toPath()), StandardCharsets.UTF_8);
        assertTrue(listed.contains("an-essentialsx-key-essence-does-not-read"),
                "the report file does not name the value it refused: " + listed);

        final Map<Path, byte[]> before = this.snapshot();
        final List<String> second = this.migrate(source, false);
        final String again = this.text(second);
        assertTrue(again.contains("kits: 0 created, 0 updated, 1 unchanged, 0 refused"),
                "a second run did not report the kit as already imported: " + again);
        assertTrue(again.contains("items.csv: 0 created, 0 updated, 1 unchanged, 0 refused"),
                "a second run did not report the item names as already imported: " + again);
        assertTrue(again.contains("text: 0 created, 0 updated, 3 unchanged, 1 refused"),
                "a second run did not report the text pages as already imported: " + again);
        assertTrue(again.contains("spawn.yml: 0 created, 0 updated, 2 unchanged, 1 refused"),
                "a second run did not report the spawns as already imported: " + again);
        assertTrue(again.contains("userdata: 0 created, 0 updated, 1 unchanged, 0 refused"),
                "a second run did not report the player record as already imported: " + again);
        final Map<Path, byte[]> after = this.snapshot();
        assertEquals(before.keySet(), after.keySet(), "a second run created or removed a data file");
        for (final Map.Entry<Path, byte[]> entry : before.entrySet()) {
            assertTrue(Arrays.equals(entry.getValue(), after.get(entry.getKey())),
                    "a second run rewrote " + entry.getKey() + ", so the import is not repeatable");
        }
    }

    /** Writes the fixture an EssentialsX install has, into a folder of its own. */
    private void writeFixture(final File source) throws IOException {
        final File userdata = new File(source, "userdata");
        final File warps = new File(source, "warps");
        assertTrue(userdata.mkdirs() && warps.mkdirs(), "could not build the fixture folder");
        Files.write(new File(source, "config.yml").toPath(), CONFIG.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(userdata, PLAYER + ".yml").toPath(), USERDATA.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(warps, "spawn.yml").toPath(), WARPS.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "spawn.yml").toPath(), SPAWNS.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "motd.txt").toPath(), MOTD.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "rules.txt").toPath(), RULES.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "motd_admin.txt").toPath(), MOTD_ADMIN.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "notes.txt").toPath(), "an operator's own notes\n".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "items.csv").toPath(), ITEMS.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "kits.yml").toPath(), KITS.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "jail.yml").toPath(), JAILS.getBytes(StandardCharsets.UTF_8));
        Files.write(new File(source, "worth.yml").toPath(), WORTH.getBytes(StandardCharsets.UTF_8));
    }

    /** Runs the command as the console and answers everything it said. */
    private List<String> migrate(final File source, final boolean dryRun) {
        final ConsoleCommandSenderMock console = (ConsoleCommandSenderMock) server.getConsoleSender();
        while (console.nextMessage() != null) {
            // Drop whatever earlier work queued, so the lines read here are this run's.
        }
        final String command = "essence migrate essentials --from " + source.getAbsolutePath()
                + (dryRun ? " --dry-run" : "");
        assertTrue(server.dispatchCommand(console, command), "the server does not know /" + command
                + ", so there is no import for an operator to run");
        final List<String> said = new ArrayList<>();
        String next = console.nextMessage();
        while (next != null) {
            said.add(ChatColor.stripColor(next));
            next = console.nextMessage();
        }
        return said;
    }

    /** Every file under the plugin's data folder, so a run that rewrote one of them is visible. */
    private Map<Path, byte[]> snapshot() throws IOException {
        final Map<Path, byte[]> files = new java.util.TreeMap<>();
        try (java.util.stream.Stream<Path> walk = Files.walk(ess.getDataFolder().toPath())) {
            for (final Path path : (Iterable<Path>) walk::iterator) {
                if (!Files.isRegularFile(path) || path.getFileName().toString().equals("migration-report.txt")
                        || path.toString().contains("migration-backups") || path.toString().contains("usermap.bin")
                        || path.toString().contains("uuids.bin") || path.toString().contains("logs")) {
                    continue;
                }
                files.put(ess.getDataFolder().toPath().relativize(path), Files.readAllBytes(path));
            }
        }
        return files;
    }

    private String text(final List<String> said) {
        return String.join("\n", said).toLowerCase(Locale.ROOT);
    }

    private static List<String> sorted(final List<String> values) {
        final List<String> copy = new ArrayList<>(values);
        copy.sort(String::compareTo);
        return copy;
    }
}
