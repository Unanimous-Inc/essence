package dev.essence.core;

import dev.essence.api.v2.services.mail.MailMessage;
import dev.essence.legacy.api.MaxMoneyException;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Userdata has to survive a write and a fresh read from disk.
 *
 * <p>The plugin is loaded once for the whole class: a per-test MockBukkit load costs more
 * memory than the CI worker has. Each test uses its own players, so the shared data folder
 * never gets in the way.</p>
 *
 * <p>{@code cleanup()} performs a blocking save but the user cache still hands back the very
 * object that was just modified, and asking it to reload can silently do nothing while a write
 * is queued. {@link #reloadFromDisk} saves, drops the cached instance and lets the user map
 * build a new one, which parses the YAML file the same way a fresh login does.</p>
 */
public class StorageTest {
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

    private static User newUser(final String name) {
        final PlayerMock player = server.addPlayer(name);
        final User user = ess.getUser(player);
        awaitJoinSettled(user);
        user.cleanup();
        return user;
    }

    /**
     * The join flow ends a paused save transaction on an asynchronous scheduler thread. Mutating
     * the record before that lands would be swallowed by the transaction, so wait until the
     * written file has stopped changing.
     */
    private static void awaitJoinSettled(final User user) {
        final File file = userFile(user);
        final long deadline = System.currentTimeMillis() + 5000L;
        String last = null;
        long stableSince = 0L;
        while (System.currentTimeMillis() < deadline) {
            final String current = readFile(file);
            if (current != null && current.equals(last)) {
                if (stableSince == 0L) {
                    stableSince = System.currentTimeMillis();
                }
                if (System.currentTimeMillis() - stableSince >= 100L) {
                    return;
                }
            } else {
                stableSince = 0L;
            }
            last = current;
            try {
                Thread.sleep(20L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for the join flow to settle");
            }
        }
        fail("the user record never settled on disk: " + file);
    }

    private static User reloadFromDisk(final User user) {
        final PlayerMock base = (PlayerMock) user.getBase();
        user.cleanup();
        ess.getUsers().invalidate(base.getUniqueId());
        return ess.getUser(base);
    }

    private static File userFile(final User user) {
        return new File(new File(ess.getDataFolder(), "userdata"), user.getConfigUUID() + ".yml");
    }

    private static String readFile(final File file) {
        if (!file.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    @Test
    public void savedUserdataIsReadBackFromDisk() throws MaxMoneyException {
        User user = newUser("testPlayer1");
        user.setHome("home", new Location(world, 1, 2, 3));
        user.setMoney(new BigDecimal("123.45"));

        user = reloadFromDisk(user);

        assertTrue(user.getHomes().contains("home"), "the home was lost on the way to disk");
        final Location home = user.getHome("home");
        assertNotNull(home, "the home came back without a location");
        assertEquals(world.getName(), home.getWorld().getName());
        assertEquals(1.0, home.getX(), 0.0);
        assertEquals(2.0, home.getY(), 0.0);
        assertEquals(3.0, home.getZ(), 0.0);
        assertEquals(0, user.getMoney().compareTo(new BigDecimal("123.45")), "the balance was lost on the way to disk");
    }

    @Test
    public void deletedHomeStaysDeleted() throws Exception {
        User user = newUser("testPlayer2");
        user.setHome("home", new Location(world, 4, 5, 6));
        user = reloadFromDisk(user);

        user.delHome("home");
        user = reloadFromDisk(user);

        assertFalse(user.getHomes().contains("home"), "the deleted home came back from disk");
    }

    @Test
    public void flagsAndScalarsRoundTrip() {
        User user = newUser("scalarPlayer");
        user.setNickname("ScalarNick");
        user.setTeleportEnabled(false);
        user.setAutoTeleportEnabled(true);
        user.setGodModeEnabled(true);
        user.setFlyModeEnabled(true);
        user.setMuted(true);
        user.setMuteReason("spamming chat");
        user.setJail("the-pit");
        user.setJailed(true);
        user.setSocialSpyEnabled(true);
        user.setGeoLocation("Karachi, PK");
        user.setPowerToolsEnabled(false);
        user.setAcceptingPay(false);
        user.setPromptingPayConfirm(false);
        user.setPromptingClearConfirm(false);
        user.setLastMessageReplyRecipient(false);
        user.setBaltopExemptCache(true);
        user.setShouting(false);

        user = reloadFromDisk(user);

        assertEquals("ScalarNick", user.getNickname(), "nickname");
        assertFalse(user.isTeleportEnabled(), "teleportenabled");
        assertTrue(user.isAutoTeleportEnabled(), "teleportauto");
        assertTrue(user.isGodModeEnabled(), "godmode");
        assertTrue(user.isFlyModeEnabled(), "flymode");
        assertTrue(user.isMuted(), "muted");
        assertEquals("spamming chat", user.getMuteReason(), "mute reason");
        assertEquals("the-pit", user.getJail(), "jail name");
        assertTrue(user.isJailed(), "jailed");
        assertTrue(user.isSocialSpyEnabled(), "socialspy");
        assertEquals("Karachi, PK", user.getGeoLocation(), "geolocation");
        assertFalse(user.arePowerToolsEnabled(), "powertoolsenabled");
        assertFalse(user.isAcceptingPay(), "accepting-pay");
        assertFalse(user.isPromptingPayConfirm(), "confirm pay");
        assertFalse(user.isPromptingClearConfirm(), "confirm clear");
        assertFalse(user.isLastMessageReplyRecipient(), "last message reply recipient");
        assertTrue(user.isBaltopExcludeCache(), "baltop-exempt");
        assertFalse(user.isShouting(), "shouting");
    }

    @Test
    public void booleansThatDefaultToOnRoundTrip() {
        User user = newUser("onDefaultPlayer");
        user.setTeleportEnabled(true);
        user.setAutoTeleportEnabled(false);
        user.setGodModeEnabled(false);
        user.setFlyModeEnabled(false);
        user.setMuted(false);
        user.setJailed(false);
        user.setSocialSpyEnabled(false);
        user.setPowerToolsEnabled(true);
        user.setAcceptingPay(true);
        user.setShouting(true);

        user = reloadFromDisk(user);

        assertTrue(user.isTeleportEnabled(), "teleportenabled");
        assertFalse(user.isAutoTeleportEnabled(), "teleportauto");
        assertFalse(user.isGodModeEnabled(), "godmode");
        assertFalse(user.isFlyModeEnabled(), "flymode");
        assertFalse(user.isMuted(), "muted");
        assertFalse(user.isJailed(), "jailed");
        assertFalse(user.isSocialSpyEnabled(), "socialspy");
        assertTrue(user.arePowerToolsEnabled(), "powertoolsenabled");
        assertTrue(user.isAcceptingPay(), "accepting-pay");
        assertTrue(user.isShouting(), "shouting");
    }

    @Test
    public void timestampsAndCountersRoundTrip() {
        User user = newUser("timestampPlayer");
        user.setLastLogin(1_600_000_000_111L);
        user.setLastLogout(1_600_000_000_222L);
        user.setLastTeleportTimestamp(1_600_000_000_333L);
        user.setLastHealTimestamp(1_600_000_000_444L);
        user.setMuteTimeout(1_600_000_000_555L);
        user.setJailTimeout(1_600_000_000_666L);
        user.setOnlineJailedTime(1_600_000_000_777L);
        user.setKitTimestamp("daily", 1_600_000_000_888L);
        user.setKitTimestamp("weekly", 1_600_000_000_999L);
        user.addCommandCooldown(Pattern.compile("heal"), new Date(1_600_000_001_000L), true);

        user = reloadFromDisk(user);

        assertEquals(1_600_000_000_111L, user.getLastLogin(), "last login");
        assertEquals(1_600_000_000_222L, user.getLastLogout(), "last logout");
        assertEquals(1_600_000_000_333L, user.getLastTeleportTimestamp(), "last teleport");
        assertEquals(1_600_000_000_444L, user.getLastHealTimestamp(), "last heal");
        assertEquals(1_600_000_000_555L, user.getMuteTimeout(), "mute timeout");
        assertEquals(1_600_000_000_666L, user.getJailTimeout(), "jail timeout");
        assertEquals(1_600_000_000_777L, user.getOnlineJailedTime(), "online jail time");
        assertEquals(1_600_000_000_888L, user.getKitTimestamp("daily"), "kit timestamp: daily");
        assertEquals(1_600_000_000_999L, user.getKitTimestamp("weekly"), "kit timestamp: weekly");
        assertEquals(new Date(1_600_000_001_000L), user.getCommandCooldownExpiry("heal"), "command cooldown");
        assertNull(user.getCommandCooldownExpiry("spawn"), "an unrelated command must not pick up a cooldown");
    }

    @Test
    public void loginAddressIsWrittenAlongsideTheTimestamp() {
        final PlayerMock player = server.addPlayer("addressPlayer");
        player.setAddress(new InetSocketAddress("203.0.113.7", 25565));
        User user = ess.getUser(player);
        awaitJoinSettled(user);
        user.cleanup();
        user.setLastLogin(1_600_000_002_000L);

        user = reloadFromDisk(user);

        assertEquals(1_600_000_002_000L, user.getLastLogin(), "last login");
        assertEquals("203.0.113.7", user.getLastLoginAddress(), "last login address");
    }

    @Test
    public void collectionsRoundTrip() {
        User user = newUser("collectionPlayer");
        final UUID firstIgnore = UUID.randomUUID();
        final UUID secondIgnore = UUID.randomUUID();
        final UUID mailSender = UUID.randomUUID();

        user.setUnlimited(new ItemStack(Material.DIRT), true);
        user.setUnlimited(new ItemStack(Material.STONE), true);
        user.setPowertool(new ItemStack(Material.STICK), Arrays.asList("say hello", "spawn"));
        user.setIgnoredPlayerUUIDs(Arrays.asList(firstIgnore, secondIgnore));
        user.addPastUsername("FirstPastName");
        user.addPastUsername("SecondPastName");

        final ArrayList<MailMessage> mails = new ArrayList<>();
        mails.add(new MailMessage(false, false, "MailSender", mailSender, 1_600_000_003_000L, 0L, "you have mail"));
        user.setMailList(mails);

        user = reloadFromDisk(user);

        assertTrue(user.getUnlimited().contains(Material.DIRT), "unlimited: dirt");
        assertTrue(user.getUnlimited().contains(Material.STONE), "unlimited: stone");
        assertEquals(Arrays.asList("say hello", "spawn"), user.getPowertool(Material.STICK), "powertools");
        assertTrue(user._getIgnoredPlayers().contains(firstIgnore), "ignore list: first entry");
        assertTrue(user._getIgnoredPlayers().contains(secondIgnore), "ignore list: second entry");
        assertEquals(Arrays.asList("SecondPastName", "FirstPastName"), user.getPastUsernames(), "past usernames");

        final List<MailMessage> reloaded = user.getMailMessages();
        assertEquals(1, reloaded.size(), "mail count");
        final MailMessage mail = reloaded.get(0);
        assertEquals("you have mail", mail.getMessage(), "mail body");
        assertFalse(mail.isRead(), "mail read flag");
        assertFalse(mail.isLegacy(), "mail legacy flag");
        assertEquals("MailSender", mail.getSenderUsername(), "mail sender name");
        assertEquals(mailSender, mail.getSenderUUID(), "mail sender uuid");
        assertEquals(1_600_000_003_000L, mail.getTimeSent(), "mail timestamp");
        assertEquals(1, user.getUnreadMailAmount(), "unread mail count");
    }

    @Test
    public void locationsRoundTrip() {
        User user = newUser("locationPlayer");
        user.setLastLocation(new Location(world, 12.5, 64.25, -3.75, 90.0f, 45.0f));
        user.setLogoutLocation(new Location(world, -8.0, 30.0, 4.0, 180.0f, -10.0f));

        user = reloadFromDisk(user);

        final Location last = user.getLastLocation();
        assertNotNull(last, "last location");
        assertEquals(world.getName(), last.getWorld().getName());
        assertEquals(12.5, last.getX(), 1.0e-9);
        assertEquals(64.25, last.getY(), 1.0e-9);
        assertEquals(-3.75, last.getZ(), 1.0e-9);
        assertEquals(90.0f, last.getYaw(), 1.0e-6f);
        assertEquals(45.0f, last.getPitch(), 1.0e-6f);

        final Location logout = user.getLogoutLocation();
        assertNotNull(logout, "logout location");
        assertEquals(world.getName(), logout.getWorld().getName());
        assertEquals(-8.0, logout.getX(), 1.0e-9);
        assertEquals(30.0, logout.getY(), 1.0e-9);
        assertEquals(4.0, logout.getZ(), 1.0e-9);
        assertEquals(180.0f, logout.getYaw(), 1.0e-6f);
        assertEquals(-10.0f, logout.getPitch(), 1.0e-6f);
    }

    @Test
    public void identityAndNpcFieldsRoundTrip() {
        User user = newUser("identityPlayer");
        user.setLastAccountName("StorageRenamed");
        user.addPastUsername("BeforeTheRename");
        user._setAfk(true);

        user = reloadFromDisk(user);

        assertEquals("StorageRenamed", user.getLastAccountName(), "last account name");
        assertEquals(Arrays.asList("BeforeTheRename"), user.getPastUsernames(), "past usernames");
        assertTrue(user.isAfk(), "afk");
    }

    @Test
    public void npcFlagRoundTrips() {
        User user = newUser("npcPlayer");
        user.setNPC(true);

        user = reloadFromDisk(user);

        assertTrue(user.isNPC(), "npc flag");
    }

    @Test
    public void untouchedUserKeepsDefaultsInsteadOfAnotherUsersValues() throws MaxMoneyException {
        User touched = newUser("touchedPlayer");
        touched.setNickname("TouchedNick");
        touched.setMoney(new BigDecimal("77.00"));
        touched.setHome("home", new Location(world, 9, 9, 9));
        touched.setMuted(true);
        touched.setMuteReason("touched reason");
        touched.setJailed(true);
        touched.setGodModeEnabled(true);
        touched.setFlyModeEnabled(true);
        touched.setSocialSpyEnabled(true);
        touched.setGeoLocation("Lahore, PK");
        touched.setIgnoredPlayerUUIDs(Arrays.asList(UUID.randomUUID()));
        touched.setKitTimestamp("daily", 1_600_000_004_000L);
        touched.setLastLogout(1_600_000_005_000L);

        User untouched = newUser("untouchedPlayer");
        touched = reloadFromDisk(touched);
        untouched = reloadFromDisk(untouched);

        assertEquals("TouchedNick", touched.getNickname(), "the touched user keeps its nickname");
        assertEquals(0, touched.getMoney().compareTo(new BigDecimal("77.00")), "the touched user keeps its balance");

        assertNull(untouched.getNickname(), "nickname must not leak from another user");
        assertNull(untouched.getMuteReason(), "mute reason must not leak from another user");
        assertNull(untouched.getJail(), "jail name must not leak from another user");
        assertNull(untouched.getGeoLocation(), "geolocation must not leak from another user");
        assertTrue(untouched.getHomes().isEmpty(), "homes must not leak from another user");
        assertTrue(untouched._getIgnoredPlayers().isEmpty(), "ignore list must not leak from another user");
        assertEquals(0, untouched.getMailAmount(), "mail must not leak from another user");
        assertEquals(0, untouched.getMoney().compareTo(ess.getSettings().getStartingBalance()), "balance must be the starting balance");
        assertFalse(untouched.isMuted(), "muted must stay at its default");
        assertFalse(untouched.isJailed(), "jailed must stay at its default");
        assertFalse(untouched.isGodModeEnabled(), "godmode must stay at its default");
        assertFalse(untouched.isFlyModeEnabled(), "flymode must stay at its default");
        assertFalse(untouched.isSocialSpyEnabled(), "socialspy must stay at its default");
        assertEquals(0L, untouched.getKitTimestamp("daily"), "kit delay must stay at its default");
        assertEquals(0L, untouched.getLastLogout(), "last logout must stay at its default");
        assertEquals("", untouched.getLastLoginAddress(), "login address must stay at its default");
        assertEquals(0, untouched.getUnreadMailAmount(), "unread mail must stay at its default");
    }

    @Test
    public void settingsDerivedDefaultsComeBackFromSettings() {
        User user = newUser("settingsDefaultPlayer");

        user = reloadFromDisk(user);

        assertEquals(ess.getSettings().isShoutDefault(), user.isShouting(), "shouting falls back to the configured default");
        assertEquals(ess.getSettings().isConfirmCommandEnabledByDefault("pay"), user.isPromptingPayConfirm(), "pay confirmation falls back to the configured default");
        assertEquals(ess.getSettings().isConfirmCommandEnabledByDefault("clearinventory"), user.isPromptingClearConfirm(), "clear confirmation falls back to the configured default");
        assertEquals(ess.getSettings().isLastMessageReplyRecipient(), user.isLastMessageReplyRecipient(), "reply recipient falls back to the configured default");
        assertTrue(user.isTeleportEnabled(), "teleport is enabled for a fresh user");
        assertFalse(user.isAutoTeleportEnabled(), "auto teleport is disabled for a fresh user");
        assertTrue(user.arePowerToolsEnabled(), "powertools are enabled for a fresh user");
        assertTrue(user.isAcceptingPay(), "pay is accepted by a fresh user");
        assertFalse(user.isBaltopExcludeCache(), "baltop exclusion is off for a fresh user");
        assertEquals(0, user.getMoney().compareTo(ess.getSettings().getStartingBalance()), "fresh money is the starting balance");
        assertFalse(user.hasHome(), "a fresh user has no homes");
    }
}
