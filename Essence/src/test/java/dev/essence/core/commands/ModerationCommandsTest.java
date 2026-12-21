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

import dev.essence.core.CommandSource;
import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.EssencePlayerListener;
import dev.essence.core.EssenceTimer;
import dev.essence.core.I18n;
import dev.essence.core.ISettings;
import dev.essence.core.Jails;
import dev.essence.core.OfflinePlayerStub;
import dev.essence.core.ProviderFactory;
import dev.essence.core.User;
import dev.essence.core.Warnings;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.userstorage.ModernUserMap;
import dev.essence.legacy.api.IEssence;
import dev.essence.legacy.api.TranslatableException;
import dev.essence.legacy.api.events.teleport.PreTeleportEvent;
import dev.essence.legacy.provider.DamageEventProvider;
import dev.essence.legacy.provider.Provider;
import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins the moderation commands an admin reaches for under pressure — {@code /mute}, {@code /kick},
 * {@code /ban}, {@code /tempban}, {@code /togglejail} ({@code /jail} and {@code /unjail}) — and the
 * listings that go with the jails ({@code /jails}, {@code /jailedplayers}, plus {@code /setjail} and
 * {@code /deljail} against the store), and {@code /warn clear} against the warning store. A wrong
 * refusal here is an admin who cannot act; a wrong permission is a player who gets out.
 *
 * <p>Each refusal is pinned as the shape the code actually has at this head, and those shapes differ
 * between siblings. {@code /kick}, {@code /ban} and {@code /tempban} exempt a target only from a
 * player sender (the console reaches every exempt player), {@code /mute} and {@code /jail} refuse an
 * exempt target from any sender, and {@code /mute}, {@code /kick}, {@code /ban} report a refusal by
 * throwing a {@link TranslatableException} while {@code /tempban} and {@code /jail} send the sentence
 * and return. The tests below pin each of those as observed so a later change to one of them is
 * visible; the divergences are reported rather than fixed here.</p>
 *
 * <p>The selector denial path is not re-pinned: {@code NativeSelectorsTest} already covers a player
 * running {@code /mute @a} without {@code essence.selectors.all} at this head.</p>
 *
 * <p>{@code /deljail} removes the key as it is spelled in {@code jail.yml}, and {@code /warn clear} the
 * key as {@code warn.yml} spells it, not a lowercased path that resolves to a virtual node, so those
 * cases write the file by hand and read it back from disk as well as checking the store.</p>
 *
 * <p>One server and one plugin load for the class, as in {@code WarpCommandsTest}: enabling Essence
 * registers the whole command and permission set, and repeating that per test method exhausts the
 * test worker heap.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ModerationCommandsTest {

    private static final long MINUTE = 60000L;
    /** How long a rebuild from the userdata file waits for the save to land, and how often it looks. */
    private static final long RELOAD_TIMEOUT_MS = 10000L;
    private static final long RELOAD_POLL_MS = 10L;
    /** One warning record as {@code Warnings.Warning#serialize} writes it, for a hand-edited {@code warn.yml}. */
    private static final String WARN_RECORD = "1700000000000;console;griefing";

    private ServerMock server;
    private Essence ess;
    private World world;
    private CommandSource console;
    private Commandmute mute;
    private Commandkick kick;
    private Commandkill kill;
    private Commandban ban;
    private Commandtempban tempban;
    private Commandtogglejail togglejail;
    private Commandjails jails;
    private Commandjailedplayers jailedPlayers;
    private Commandsetjail setjail;
    private Commanddeljail deljail;
    private Commandwarn warn;
    private EssencePlayerListener chat;
    private KickRecorder kicks;
    private TeleportRecorder teleports;
    private TeleportBlocker teleportBlocker;
    private DamageBlocker damageBlocker;
    private final List<PlayerMock> created = new ArrayList<>();
    private final List<User> createdUsers = new ArrayList<>();

    /**
     * A lookup whose exact name misses runs on a worker thread, and the nick it sets plus the profile it sends are
     * Bukkit calls that belong on the primary thread.
     */
    @Test
    public void aSeenLookupAnsweredFromAWorkerThreadIsMarshalled() throws Exception {
        final SeenRecorder recorder = new SeenRecorder();
        final PlayerMock admin = this.server.addPlayer("seenAdmin");
        final NickRecordingPlayer target = new NickRecordingPlayer(this.server, "seenPartialTarget", recorder);
        this.server.addPlayer(target);
        this.ess.getUser(target);
        final Commandseen seen = new Commandseen();
        seen.setEssence(this.ess);

        seen.run(this.server, new RecordingSource(this.ess, admin, recorder), "seen", new String[]{"seenPartial"});

        final long deadline = System.currentTimeMillis() + 5000L;
        while (!recorder.events().contains("reply") && System.currentTimeMillis() < deadline) {
            this.server.getScheduler().performTicks(1L);
            Thread.sleep(20L);
        }

        final List<String> events = recorder.events();
        final List<Thread> threads = recorder.threads();
        assertFalse(events.isEmpty(),
            "the fixture never reached the lookup: /seen on a partial name has to answer something");
        for (int i = 0; i < events.size(); i++) {
            assertSame(Thread.currentThread(), threads.get(i),
                "/seen ran its " + events.get(i) + " on " + threads.get(i).getName() + " rather than the primary "
                    + "thread, where a nick and a reply to a connection belong");
        }
        assertTrue(events.contains("nick"),
            "the fixture never reached User#setDisplayNick: change-displayname has to be on for the mutation to run");
        assertTrue(events.indexOf("nick") < events.indexOf("reply"),
            "the profile reply carries the nick, so the nick has to be set first: " + events);
    }

    /** One ordered record of what a /seen run did and which thread it did it on. */
    private static final class SeenRecorder {
        private final List<String> events = new ArrayList<>();
        private final List<Thread> threads = new ArrayList<>();

        synchronized void record(final String event) {
            this.events.add(event);
            this.threads.add(Thread.currentThread());
        }

        synchronized List<String> events() {
            return new ArrayList<>(this.events);
        }

        synchronized List<Thread> threads() {
            return new ArrayList<>(this.threads);
        }
    }

    /** Records each reply it sends, and the thread it was sent from. */
    private static final class RecordingSource extends CommandSource {
        private final SeenRecorder recorder;

        RecordingSource(final Essence ess, final CommandSender sender, final SeenRecorder recorder) {
            super(ess, sender);
            this.recorder = recorder;
        }

        @Override
        public void sendTl(final String tlKey, final Object... args) {
            this.recorder.record("reply");
            super.sendTl(tlKey, args);
        }
    }

    /** Records the display name it is given, and the thread that set it. */
    private static final class NickRecordingPlayer extends PlayerMock {
        private final SeenRecorder recorder;

        NickRecordingPlayer(final ServerMock server, final String name, final SeenRecorder recorder) {
            super(server, name);
            this.recorder = recorder;
        }

        @Override
        public void setDisplayName(final String name) {
            // PlayerMock's own constructor sets the display name, before this field is assigned.
            if (this.recorder != null) {
                this.recorder.record("nick");
            }
            super.setDisplayName(name);
        }
    }

    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);

        // A user lookup writes userdata asynchronously; without the folder, that task fails the plugin.
        final File userdata = new File(this.ess.getDataFolder(), "userdata");
        if (!userdata.exists()) {
            userdata.mkdirs();
        }

        this.world = this.server.addSimpleWorld("moderationWorld");
        this.console = new CommandSource(this.ess, this.server.getConsoleSender());

        this.mute = new Commandmute();
        this.mute.setEssence(this.ess);
        this.kick = new Commandkick();
        this.kick.setEssence(this.ess);
        this.kill = new Commandkill();
        this.kill.setEssence(this.ess);
        this.installDamageProvider();
        this.ban = new Commandban();
        this.ban.setEssence(this.ess);
        this.tempban = new Commandtempban();
        this.tempban.setEssence(this.ess);
        this.togglejail = new Commandtogglejail();
        this.togglejail.setEssence(this.ess);
        this.jails = new Commandjails();
        this.jails.setEssence(this.ess);
        this.jailedPlayers = new Commandjailedplayers();
        this.jailedPlayers.setEssence(this.ess);
        this.setjail = new Commandsetjail();
        this.setjail.setEssence(this.ess);
        this.deljail = new Commanddeljail();
        this.deljail.setEssence(this.ess);
        this.warn = new Commandwarn();
        this.warn.setEssence(this.ess);

        this.chat = new EssencePlayerListener(this.ess);

        this.kicks = new KickRecorder();
        this.server.getPluginManager().registerEvents(this.kicks, this.ess);
        this.teleports = new TeleportRecorder();
        this.server.getPluginManager().registerEvents(this.teleports, this.ess);
        this.teleportBlocker = new TeleportBlocker();
        this.server.getPluginManager().registerEvents(this.teleportBlocker, this.ess);
        this.damageBlocker = new DamageBlocker();
        this.server.getPluginManager().registerEvents(this.damageBlocker, this.ess);

        this.forceUnsafeTeleports();
    }

    @AfterAll
    public void unloadServerAndPlugin() throws Exception {
        Essence.TESTING = true;
        this.removeAllJails();
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void resetFixtures() throws Exception {
        Essence.TESTING = true;
        this.removeAllJails();
        this.kicks.clear();
        this.teleports.clear();
        this.teleportBlocker.clear();
        this.damageBlocker.clear();
        this.collectConsoleMessages();
    }

    @AfterEach
    public void resetState() {
        for (final User user : this.createdUsers) {
            user.setMuted(false);
            user.setMuteTimeout(0);
            user.setMuteReason(null);
            user.setJailed(false);
            user.setJail(null);
            user.setJailTimeout(0);
            user.setOnlineJailedTime(0);
        }
        for (final PlayerMock player : this.created) {
            this.server.getBanList(BanList.Type.NAME).pardon(player.getName());
            player.disconnect();
        }
        this.created.clear();
        this.createdUsers.clear();
        Essence.TESTING = true;
    }

    // ---------------------------------------------------------------- mute

    @Test
    public void muteStoresTheStatedDurationAsAnExpiry() throws Exception {
        final PlayerMock target = this.player("muteForFifteen");
        final User user = this.ess.getUser(target);
        final long requested = System.currentTimeMillis();

        this.runAsConsole(this.mute, "muteForFifteen", "15m");

        assertTrue(user.getMuted(),
                "/mute with a duration did not mute the player: if Commandmute stopped setting the muted flag when a duration is given, an expiry is stored against a player who can still speak");
        this.assertMuteExpiry(user, requested + 14 * MINUTE, requested + 16 * MINUTE,
                "a 15m mute did not store an expiry about fifteen minutes out: if Commandmute stopped handing DateUtil.parseDateDiff's result to User#setMuteTimeout, or that duration was resolved against a different instant, the mute ends at the wrong time");
    }

    @Test
    public void muteWithoutWordsAfterTheDurationStoresNoReason() throws Exception {
        final PlayerMock target = this.player("muteNoReason");

        this.runAsConsole(this.mute, "muteNoReason", "1h");

        assertNull(this.ess.getUser(target).getMuteReason(),
                "a mute with no words after the duration stored a reason anyway: if Commandmute stopped turning the empty getFinalArg(args, 2) into a null reason, User#hasMuteReason turns true and the player is shown the mutedPlayerReason wording with a blank cause");
    }

    @Test
    public void muteReadsTheWordsAfterTheDurationAsTheReason() throws Exception {
        final PlayerMock target = this.player("muteWithReason");

        this.runAsConsole(this.mute, "muteWithReason", "10m", "griefing", "spawn");

        assertEquals("griefing spawn", this.ess.getUser(target).getMuteReason(),
                "the words after the duration were not stored as the mute reason: if Commandmute stopped reading them with getFinalArg(args, 2) — taking only args[2], or treating the duration itself as the reason — the player never hears why they are silenced");
    }

    @Test
    public void aMutedPlayerCannotSpeakAndIsToldSo() throws Exception {
        final PlayerMock target = this.player("muteChat");
        this.runAsConsole(this.mute, "muteChat");
        this.collectMessages(target);

        assertTrue(this.deliverChatLine(target),
                "a muted player's chat line reached the server: if EssencePlayerListener#onPlayerChat stopped cancelling the event when User#isMuted() is true, a mute blocks nothing at all");
        assertTrue(this.collectMessages(target).contains(this.expected("voiceSilenced")),
                "the muted player was not told they are silenced: if onPlayerChat stopped calling User#notifyMuted, their chat vanishes with no explanation and every retry fails silently");
    }

    @Test
    public void aMuteThatExpiresWhileTheServerRunsLetsThePlayerSpeakAgain() throws Exception {
        final PlayerMock target = this.player("muteExpiring");
        this.runAsConsole(this.mute, "muteExpiring", "5m");
        assertTrue(this.ess.getUser(target).getMuted(),
                "a 5m mute did not take effect, so the expiry below is never exercised: if Commandmute stopped setting the muted flag, the sweep has nothing to lift");
        this.collectMessages(target);

        // The user map keeps players in a Guava cache of soft references, so a GC can drop one at any point between
        // the mute and the sweep and the next lookup rebuilds the User from the userdata file. The rebuild is forced
        // here so this case always runs on a rebuilt User instead of on whichever instance a collection happened to
        // leave behind, and the expired deadline is then written to the instance the map serves and drained to disk,
        // so the sweep is handed that deadline whether or not anything is collected between here and there.
        ((ModernUserMap) this.ess.getUsers()).invalidate(target.getUniqueId());
        final User armed = this.ess.getUser(target);
        armed.setMuted(true);
        armed.setMuteTimeout(System.currentTimeMillis() - 1000L);
        EssenceConfiguration.flushPendingWrites();

        this.sweepModerationState(target);

        // The sweep resolves users through the user map, and the map may serve a freshly loaded User instead of the
        // instance armed above; the instance it serves after the sweep is the one the expiry was applied to, so it is
        // the one the claims below are read from.
        final User swept = this.ess.getUser(target);
        assertFalse(swept.getMuted(),
                "the mute outlived its expiry on the running server: if EssenceTimer#run stopped calling User#checkMuteTimeout, or checkMuteTimeout stopped clearing the mute once the stored expiry is in the past, a temporary mute only lifts at the next login");
        assertEquals(0L, swept.getMuteTimeout(),
                "the expired mute kept its deadline: if User#checkMuteTimeout stopped resetting the timeout while clearing the flag, the next mute inherits a timestamp in the past and expires on the first sweep");
        assertTrue(this.collectMessages(target).contains(this.expected("canTalkAgain")),
                "the player was freed from the mute without being told: if checkMuteTimeout stopped sending canTalkAgain, they keep quiet because the last thing they heard was that they were silenced");
        assertFalse(this.deliverChatLine(target),
                "the player is still silenced after the sweep that lifted the mute: if the chat gate read something other than User#isMuted(), or checkMuteTimeout cleared the deadline but not the flag, the sentence never ends");
    }

    @Test
    public void unmuteClearsTheMuteItsExpiryAndItsReason() throws Exception {
        final PlayerMock target = this.player("unmuteTarget");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.mute, "unmuteTarget", "1d", "cool", "off");
        assertTrue(user.getMuted(),
                "the 1d mute did not take effect, so the unmute below has nothing to lift: if Commandmute stopped setting the muted flag, this test no longer covers the unmute path");

        this.runAsConsoleLabeled(this.mute, "unmute", "unmuteTarget");

        assertFalse(user.getMuted(),
                "/unmute left the player muted: if Commandmute stopped reading isUnmute from its command label, '/unmute <player>' runs the mute path and silences the player it was asked to free");
        assertEquals(0L, user.getMuteTimeout(),
                "/unmute left the expiry behind: if Commandmute stopped clearing User#setMuteTimeout when a mute is lifted, User#notifyMuted keeps printing a remaining sentence for a silence that is over");
        assertNull(user.getMuteReason(),
                "/unmute left the reason behind: if Commandmute stopped clearing User#setMuteReason on the toggle-off path, /whois reports a cause for a silence that ended");
    }

    @Test
    public void unmuteOfAPlayerWhoIsNotMutedDoesNotMuteThem() throws Exception {
        final PlayerMock target = this.player("notMutedYet");
        final User user = this.ess.getUser(target);

        this.runAsConsoleLabeled(this.mute, "unmute", "notMutedYet");

        assertFalse(user.getMuted(),
                "/unmute muted a player who was not muted: if Commandmute's early return for an unmute of an unmuted player was dropped, the toggle at the end of the command flips false to true and an admin lifting a silence imposes one");
        assertTrue(this.collectConsoleMessages().contains(this.expected("playerNotMuted", user.getDisplayName())),
                "/unmute gave the admin no answer for an unmuted player: if Commandmute stopped reporting playerNotMuted on that early return, the admin cannot tell a lifted silence from a mistyped name");
    }

    @Test
    public void muteFromTheConsoleRefusesAnExemptPlayer() throws Exception {
        final PlayerMock target = this.player("muteProtected", "essence.mute.exempt");
        Essence.TESTING = false;

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole(this.mute, "muteProtected", "5m"));

        assertEquals("muteExempt", thrown.getTlKey(),
                "an exempt player was not refused the way the mute command refuses: if Commandmute stopped throwing muteExempt for essence.mute.exempt — for example by moving the check behind a sender.isPlayer() guard, as its siblings have it — the console silences a protected player and the admin reads a different sentence");
        assertFalse(this.ess.getUser(target).getMuted(),
                "the exempt player was muted before the refusal surfaced: the exemption has to be decided before User#setMuted");
    }

    @Test
    public void muteRefusesAnOfflinePlayerFromAPlayerSender() throws Exception {
        final PlayerMock target = this.player("muteOffline");
        target.disconnect();
        final PlayerMock admin = this.player("muteOfflineBy");

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(admin, this.mute, "muteOffline", "5m"));

        assertEquals("muteExemptOffline", thrown.getTlKey(),
                "a player sender muted an offline player without essence.mute.offline: if Commandmute stopped gating an offline target behind that node, any staffer who can mute also reaches players who are not there to answer for themselves");
        assertFalse(this.ess.getUser(target).getMuted(),
                "the offline player was muted despite the refusal: the essence.mute.offline check has to run before the mute is written");
    }

    /**
     * A silence the player's file refuses is not a silence. {@code User#setMuted}, {@code setMuteReason} and
     * {@code setMuteTimeout} each handed their write to a queue that only logs a refusal, so `/mute` told the moderator
     * the player was silenced while the user file never held the flag: the next start cleared it and nobody knew.
     *
     * <p>The refusal is real rather than stubbed: the player's own data file is replaced by a directory, so no writer
     * can put bytes at that path. The setter is called directly, because the command in front of it can refuse for a
     * reason of its own.</p>
     */
    @Test
    public void aMuteTheFileRefusesIsNotServed() throws Exception {
        final PlayerMock target = this.player("muteUnwritten");
        final User user = this.ess.getUser(target);
        final File userFile = new File(new File(this.ess.getDataFolder(), "userdata"),
                target.getUniqueId() + ".yml");
        assertFalse(user.isMuted(),
                "the fixture has to start with an unmuted player, or the flag below could pass for one this call wrote");

        try {
            this.replaceWithDirectory(userFile);
            assertThrows(IllegalStateException.class, () -> user.setMuted(true),
                    "User#setMuted answered as though it had silenced a player whose file would not keep it");
        } finally {
            assertTrue(userFile.delete(),
                    "the directory standing in for the player's data file could not be removed, so the rest of the "
                            + "class would run on a file it cannot write: " + userFile);
        }

        assertFalse(user.isMuted(),
                "a silence the file refused is served by the store, so /mute list and the chat gate act on it until a "
                        + "restart silently lifts it");
    }

    // ---------------------------------------------------------------- kick

    @Test
    public void kickDisconnectsTheTargetWithTheStatedReason() throws Exception {
        final PlayerMock target = this.player("kickTarget");
        // The notice goes to the players holding essence.kick.notify, and Essence.TESTING denies every
        // node, so the reader of the notice has to be granted it for the wording to be observable.
        final PlayerMock admin = this.player("kickAdmin", "essence.kick.notify");
        Essence.TESTING = false;

        this.runAsPlayer(admin, this.kick, "kickTarget", "spam", "in", "chat");

        assertEquals(1, this.kicks.size(),
                "/kick did not disconnect its target: if Commandkick stopped calling Player#kickPlayer, the kick is a chat notice and nothing more");
        assertFalse(target.isOnline(),
                "the target of /kick is still online: if Commandkick stopped calling Player#kickPlayer and only broadcast the notice, the admin believes they removed a player who never left");
        assertTrue(this.collectMessages(admin).contains(this.expected("playerKicked", admin.getDisplayName(), "kickTarget", "spam in chat")),
                "the kick notice did not carry the reason the admin typed: if Commandkick stopped reading getFinalArg(args, 1) — or took only the first word — the server reads a different sentence and the target never learns why");
    }

    @Test
    public void kickRefusesAnExemptPlayer() throws Exception {
        final PlayerMock target = this.player("kickProtected", "essence.kick.exempt");
        final PlayerMock admin = this.player("kickRefusedBy");
        Essence.TESTING = false;

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(admin, this.kick, "kickProtected"));

        assertEquals("kickExempt", thrown.getTlKey(),
                "/kick no longer refuses a player holding essence.kick.exempt: if that check was dropped or its node renamed, any staffer kicks the staff above them");
        assertTrue(target.isOnline(),
                "the exempt player was kicked anyway: the exemption has to be decided before Player#kickPlayer");
        assertEquals(0, this.kicks.size(),
                "an exempt target produced a kick event: nothing may reach Player#kickPlayer for a refused kick");
    }

    @Test
    public void kickFromTheConsoleActsOnAnExemptPlayer() throws Exception {
        // Pinned as observed, and diverging from /mute and /jail: the exemption sits behind a
        // 'sender is a player' guard here, so the console remains able to remove a protected player.
        final PlayerMock target = this.player("kickExemptConsole", "essence.kick.exempt");
        Essence.TESTING = false;

        this.runAsConsole(this.kick, "kickExemptConsole");

        assertEquals(1, this.kicks.size(),
                "/kick from the console skipped the essence.kick.exempt player: if that exemption stopped sitting behind Commandkick's 'sender is a player' guard, the console — the only sender that can act on protected staff — silently stops working");
        assertFalse(target.isOnline(),
                "the console's /kick left the exempt player online: if the kick stopped reaching Player#kickPlayer for a console sender, the command answers success and does nothing");
    }

    @Test
    public void kickRefusesAPlayerTheSenderCannotSee() throws Exception {
        final PlayerMock target = this.player("kickVanished");
        final PlayerMock admin = this.player("kickBlind");
        this.ess.getUser(target).setHidden(true);
        admin.hidePlayer(this.ess, target);

        assertThrows(PlayerNotFoundException.class, () -> this.runAsPlayer(admin, this.kick, "kickVanished"),
                "/kick reached a player its sender cannot see: if Commandkick's isHidden/isHiddenFrom guard was dropped, an admin can act on vanished staff who are meant to be off their screen and off their tab list");
        assertEquals(0, this.kicks.size(),
                "a kick was issued against a player the sender cannot see: the hidden check has to run before Player#kickPlayer");
    }

    @Test
    public void kickActsOnAVanishedPlayerWhenTheSenderMayInteractVanished() throws Exception {
        final PlayerMock target = this.player("kickVanishedGranted");
        final PlayerMock admin = this.player("kickSeesVanished", "essence.vanish.interact");
        this.ess.getUser(target).setHidden(true);
        admin.hidePlayer(this.ess, target);
        Essence.TESTING = false;

        this.runAsPlayer(admin, this.kick, "kickVanishedGranted");

        assertEquals(1, this.kicks.size(),
                "an admin holding essence.vanish.interact was refused a vanished target: if Commandkick stopped consulting User#canInteractVanished, the one node that lets staff act on vanished players no longer does anything");
    }

    // ---------------------------------------------------------------- ban and tempban

    @Test
    public void banStoresAPermanentEntryWithTheReason() throws Exception {
        final PlayerMock target = this.player("banTarget");

        this.runAsConsole(this.ban, "banTarget", "griefing", "spawn");

        final BanEntry<?> entry = this.banEntry("banTarget");
        assertNotNull(entry,
                "/ban left no entry in the name ban list: if Commandban stopped calling BanList#addBan, the kicked player walks straight back in on their next login");
        assertNull(entry.getExpiration(),
                "/ban stored an expiry for a permanent ban: if Commandban's addBan call started passing a date, the ban lifts itself at that moment and the player returns");
        assertEquals("griefing spawn", entry.getReason(),
                "the ban entry lost the reason the admin typed: if Commandban stopped reading getFinalArg(args, 1), the player's disconnect screen and /banlist show the default wording instead");
        assertFalse(target.isOnline(),
                "/ban left the player online: if Commandban stopped calling Player#kickPlayer after adding the entry, the banned player keeps playing until they happen to reconnect");
    }

    @Test
    public void tempbanStoresAnExpiryInsteadOfAPermanentBan() throws Exception {
        final PlayerMock target = this.player("tempbanTarget");
        final long requested = System.currentTimeMillis();

        this.runAsConsole(this.tempban, "tempbanTarget", "30m", "griefing");

        final BanEntry<?> entry = this.banEntry("tempbanTarget");
        assertNotNull(entry,
                "/tempban left no entry in the name ban list: if Commandtempban stopped calling BanList#addBan, the target is kicked for thirty minutes and free to return at once");
        final Date expiry = entry.getExpiration();
        assertNotNull(expiry,
                "/tempban stored a permanent ban: if Commandtempban passed null instead of new Date(banTimestamp) to BanList#addBan, nothing ever lifts the ban and nothing tells the admin that their temporary punishment is forever");
        final long expiryMillis = expiry.getTime();
        assertTrue(expiryMillis >= requested + 29 * MINUTE && expiryMillis <= requested + 31 * MINUTE,
                "/tempban stored an expiry about thirty minutes out but not this one: if Commandtempban resolved the duration against a different instant, the ban ends at the wrong time (stored " + expiryMillis + ", requested between " + (requested + 29 * MINUTE) + " and " + (requested + 31 * MINUTE) + ")");
        assertEquals("griefing", entry.getReason(),
                "the ban entry kept the duration in the reason: if Commandtempban stopped stripping it out with DateUtil.removeTimePattern, the player is shown '30m griefing' as the reason for their ban");
        assertFalse(target.isOnline(),
                "/tempban left the player online: if Commandtempban stopped calling Player#kickPlayer after adding the entry, the ban only takes effect at the next login");
    }

    @Test
    public void banRefusesAnExemptPlayer() throws Exception {
        final PlayerMock target = this.player("banProtected", "essence.ban.exempt");
        final PlayerMock admin = this.player("banRefusedBy");
        Essence.TESTING = false;

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsPlayer(admin, this.ban, "banProtected"));

        assertEquals("banExempt", thrown.getTlKey(),
                "/ban no longer refuses a player holding essence.ban.exempt: if that check was dropped or its node renamed, a staffer bans the owner of the server");
        assertNull(this.banEntry("banProtected"),
                "an exempt player was written to the ban list: the exemption has to be decided before BanList#addBan");
        assertTrue(target.isOnline(),
                "the exempt player was kicked anyway: nothing may reach Player#kickPlayer for a refused ban");
    }

    @Test
    public void tempbanRefusesAnExemptPlayerAndLeavesTheBanListAlone() throws Exception {
        final PlayerMock target = this.player("tempbanProtected", "essence.tempban.exempt");
        final PlayerMock admin = this.player("tempbanRefusedBy");
        Essence.TESTING = false;

        this.runAsPlayer(admin, this.tempban, "tempbanProtected", "10m");

        assertNull(this.banEntry("tempbanProtected"),
                "an exempt player was written to the ban list by /tempban: if the essence.tempban.exempt check was dropped or moved after BanList#addBan, the entry exists whether or not the refusal follows");
        assertTrue(target.isOnline(),
                "the exempt player was kicked by /tempban: the exemption has to be decided before Player#kickPlayer");
        assertTrue(this.collectMessages(admin).contains(this.expected("tempbanExempt")),
                "the refused admin was not told the target is exempt: if Commandtempban stopped sending tempbanExempt — it sends the sentence and returns where /ban throws — a refused tempban looks like a successful one");
    }

    // ---------------------------------------------------------------- kill

    /**
     * A protection plugin that cancels the damage is the normal way a {@code /kill} is refused on a real
     * server. The command returned without a word, so the sender was left believing the kill had been issued.
     */
    @Test
    public void killTellsTheSenderWhenAnotherPluginCancelsTheDamage() throws Exception {
        final PlayerMock target = this.player("killCancelledTarget");
        final PlayerMock admin = this.player("killCancelledBy");
        this.damageBlocker.block(target.getName());
        this.collectMessages(admin);

        this.runAsPlayer(admin, this.kill, target.getName());

        assertEquals(target.getMaxHealth(), target.getHealth(),
                "/kill killed a player whose damage another plugin cancelled: the refusal has to leave the player alive");
        assertTrue(this.collectMessages(admin).contains(this.expected("killCancelled", target.getDisplayName())),
                "the sender was told nothing when the damage was cancelled, so a refused kill reads as a kill that "
                        + "happened: the cancelled branch must name the cancellation");
    }

    @Test
    public void killStillKillsTheTargetWhenNothingCancelsTheDamage() throws Exception {
        final PlayerMock target = this.player("killAllowedTarget");
        final PlayerMock admin = this.player("killAllowedBy");
        this.collectMessages(admin);

        this.runAsPlayer(admin, this.kill, target.getName());

        assertTrue(target.getHealth() <= 0.0,
                "the fixture did not kill the player, so the refusal case above proves nothing: if the cancelled "
                        + "branch is no longer reached, this case has to fail instead");
        assertTrue(this.collectMessages(admin).contains(this.expected("kill", target.getDisplayName())),
                "a kill that happened is no longer reported to the sender");
    }

    // ---------------------------------------------------------------- jail

    @Test
    public void jailSendsTheOnlinePlayerToTheNamedCell() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailTarget");
        this.teleports.clear();

        this.runAsConsole(this.togglejail, "jailTarget", "cell");

        final User user = this.ess.getUser(target);
        assertTrue(user.isJailed(),
                "/jail did not record the sentence: if Commandtogglejail stopped setting User#setJailed in the callback that Jails#sendToJail resolves, the player is teleported into the cell and left free to walk out");
        assertEquals("cell", user.getJail(),
                "/jail did not record which cell the player is in: if Commandtogglejail stopped calling User#setJail(jailName), nothing returns them to the cell on respawn and '/unjail <player> <cell>' cannot match");
        final PreTeleportEvent teleport = this.teleports.only();
        this.assertSameBlock(this.at(10, 64, 10), teleport.getTarget().getLocation(),
                "/jail did not send the player to the cell that was named: if Commandtogglejail passed something other than the resolved jail name to Jails#sendToJail, or Jails#sendToJail stopped resolving the stored location, the player is jailed somewhere other than the cell");
    }

    /**
     * A jail teleport that never happens must not leave a sentence behind. {@code Jails#sendToJail} writes the
     * cell into the player's data from the teleport's continuation, so a continuation that runs for a refused
     * teleport records a cell the player was never taken to, and the admin is left believing the jail was served.
     */
    @Test
    public void aRefusedJailTeleportLeavesThePlayerUnjailedAndTellsTheAdmin() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailBlockedTarget");
        final User user = this.ess.getUser(target);
        this.collectConsoleMessages();
        this.teleports.clear();
        this.teleportBlocker.block(target.getName());

        this.runAsConsole(this.togglejail, "jailBlockedTarget", "cell");

        assertEquals(1, this.teleports.count(),
                "the jail teleport never reached PreTeleportEvent, so it was never attempted and the refusal below proves nothing");
        assertFalse(user.isJailed(),
                "/jail marked a player who never left their spot as jailed: if Commandtogglejail set User#setJailed without waiting for the teleport's result, a refused teleport starts a sentence the player cannot serve");
        assertNull(user.getJail(),
                "/jail recorded a cell for a teleport that was refused: if Jails#sendToJail kept writing User#setJail from the continuation whatever the result, the player's data names a cell they were never taken to and the admin has no reason to look again");
        assertTrue(this.collectConsoleMessages().contains(this.expected("jailTeleportFailed", user.getName(), "cell")),
                "the admin was told nothing about the refused teleport: if Commandtogglejail kept answering only the success branch, /jail looks like it worked and nobody knows the player is still free");
    }

    /**
     * The other half of the same continuation: a teleport that did happen has to leave a sentence the next load
     * of the player's data still reads, which is what the respawn and join checks consult.
     */
    @Test
    public void aSuccessfulJailSurvivesAReloadOfTheUsersData() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailReloadTarget");
        final User user = this.ess.getUser(target);

        this.runAsConsole(this.togglejail, "jailReloadTarget", "cell", "10m");

        assertTrue(user.isJailed(),
                "the fixture did not jail the player, so the reload below proves nothing: if the harness stopped reaching the online jail path, this test no longer covers the success case");
        final User reloaded = this.reloadFromDisk(user, record -> record.isJailed());
        assertTrue(reloaded.isJailed(),
                "the jail flag did not survive a reload of the user's data: if Commandtogglejail stopped setting User#setJailed alongside the teleport, or the flag stopped being saved, the next join reads a free player and the sentence is over at once");
        assertEquals("cell", reloaded.getJail(),
                "the cell name did not survive a reload of the user's data: if the continuation that writes User#setJail began skipping the successful teleport too, nothing returns the player to the cell after a restart");
    }

    @Test
    public void jailRecordsTheCellAndTheSentenceOnAnOfflinePlayer() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailOfflineTarget");
        final User user = this.ess.getUser(target);
        target.disconnect();
        final long requested = System.currentTimeMillis();

        this.runAsConsole(this.togglejail, "jailOfflineTarget", "cell", "10m");

        assertTrue(user.isJailed(),
                "/jail did not record the sentence: if Commandtogglejail stopped setting User#setJailed once the teleport resolves, an offline player is told about a jail that nothing enforces");
        assertEquals("cell", user.getJail(),
                "/jail did not record which cell the player is in: if Commandtogglejail stopped calling User#setJail(jailName), nothing returns them to the cell on respawn and '/unjail <player> <cell>' cannot match");
        this.assertJailExpiry(user, requested + 9 * MINUTE, requested + 11 * MINUTE,
                "a 10m sentence did not store an expiry about ten minutes out: if Commandtogglejail stopped handing resolveDateArgument's result to User#setJailTimeout, the sentence is permanent or already over");
        assertEquals(0L, user.getOnlineJailedTime(),
                "a 10m sentence counted online time with jail-online-time off: if Commandtogglejail stopped choosing between the two clocks, the player serves ten minutes of play time instead of ten wall minutes");
    }

    @Test
    public void unjailReleasesThePlayerAndClearsTheSentence() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("unjailTarget");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.togglejail, "unjailTarget", "cell", "10m");
        assertTrue(user.isJailed(),
                "the fixture did not jail the player, so the release below proves nothing: if Commandtogglejail stopped setting User#setJailed, this test no longer covers /unjail");

        this.runAsConsole(this.togglejail, "unjailTarget");

        assertFalse(user.isJailed(),
                "/unjail left the player jailed: if Commandtogglejail stopped treating a call with no cell as the release, the player serves a sentence the admin has already lifted");
        assertNull(user.getJail(),
                "/unjail left the cell on the player: if Commandtogglejail stopped clearing User#setJail, the jail listener keeps returning them to a cell they were released from");
        assertEquals(0L, user.getJailTimeout(),
                "/unjail left the sentence deadline behind: if Commandtogglejail stopped resetting User#setJailTimeout on release, the next sweep re-releases them and the next jail inherits a deadline in the past");
        assertTrue(this.collectConsoleMessages().contains(this.expected("jailReleased", user.getName())),
                "the admin was not told the player was released: if Commandtogglejail stopped sending jailReleased on the release, a successful /unjail is indistinguishable from a mistyped name");
    }

    @Test
    public void unjailWorksAfterTheCellIsDeletedFromTheConfig() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailDeletedCell");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.togglejail, "jailDeletedCell", "cell");
        assertTrue(user.isJailed(),
                "the fixture did not jail the player, so deleting the cell below proves nothing");

        this.ess.getJails().removeJail("cell");
        assertEquals(0, this.ess.getJails().getCount(),
                "the cell was not removed, so the release below still finds it: the jail store has to be empty for this case");

        this.runAsConsole(this.togglejail, "jailDeletedCell");

        assertFalse(user.isJailed(),
                "a player stayed jailed after their cell was deleted: if Commandtogglejail's release path started resolving the cell through Jails#getJail, the lookup throws jailNotExist and an admin can no longer free anyone held in a cell they removed");
        assertNull(user.getJail(),
                "the released player still points at the deleted cell: if the release stopped clearing User#setJail, the jail listener keeps trying to return them to a jail that no longer exists");
    }

    @Test
    public void jailRefusesAnExemptPlayerFromTheConsole() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailProtected", "essence.jail.exempt");
        Essence.TESTING = false;

        this.runAsConsole(this.togglejail, "jailProtected", "cell");

        assertFalse(this.ess.getUser(target).isJailed(),
                "an exempt player was jailed: if Commandtogglejail stopped checking essence.jail.exempt before the JailStatusChangeEvent, the console jails a protected staff member");
        assertTrue(this.collectConsoleMessages().contains(this.expected("mayNotJail")),
                "the refused admin was not told the player may not be jailed: if Commandtogglejail stopped sending mayNotJail on that refusal, /jail looks like it worked and the player stays free");
    }

    @Test
    public void jailRefusesAnOfflinePlayerFromAPlayerSender() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailOfflineRefused");
        final User user = this.ess.getUser(target);
        target.disconnect();
        final PlayerMock admin = this.player("jailOfflineBy");

        this.runAsPlayer(admin, this.togglejail, "jailOfflineRefused", "cell");

        assertFalse(user.isJailed(),
                "a player sender jailed an offline player without essence.togglejail.offline: if that check was dropped, any staffer can jail players who are not online to answer for it");
        assertTrue(this.collectMessages(admin).contains(this.expected("mayNotJailOffline")),
                "the refused admin was not told the target is offline: if Commandtogglejail stopped sending mayNotJailOffline, the command answers nothing at all");
    }

    @Test
    public void jailSaysWhichCellAPlayerIsAlreadyIn() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        this.ess.getJails().setJail("yard", this.at(-20, 64, 4));
        final PlayerMock target = this.player("jailTwice");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.togglejail, "jailTwice", "cell");
        assertTrue(user.isJailed(), "the fixture did not jail the player, so the second cell below proves nothing");

        this.runAsConsole(this.togglejail, "jailTwice", "yard");

        assertEquals("cell", user.getJail(),
                "/jail moved a jailed player to a second cell: if Commandtogglejail stopped refusing a different cell while the player is already jailed, the move happens without a JailStatusChangeEvent and without telling the admin where they were");
        assertTrue(this.collectConsoleMessages().contains(this.expected("jailAlreadyIncarcerated", "cell")),
                "the admin was not told which cell the player is already in: if Commandtogglejail stopped sending jailAlreadyIncarcerated with User#getJail, a mistyped cell silently does nothing");
    }

    /**
     * An extension is an extension: the deadline it stores keeps whatever is left of the sentence and adds the
     * time just named to it. It used to overwrite the remainder, while the reply and the broadcast both said the
     * sentence had been extended.
     */
    @Test
    public void extendingAJailSentenceAddsToWhatIsLeftOfIt() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailExtendTarget");
        final User user = this.ess.getUser(target);

        this.runAsConsole(this.togglejail, "jailExtendTarget", "cell", "1h");
        final long oneHourOut = System.currentTimeMillis() + 60 * MINUTE;
        this.assertJailExpiry(user, oneHourOut - 2 * MINUTE, oneHourOut + 2 * MINUTE,
                "the fixture did not store a one-hour sentence, so the extension below proves nothing");

        this.runAsConsole(this.togglejail, "jailExtendTarget", "cell", "10m");

        this.assertJailExpiry(user, oneHourOut + 8 * MINUTE, oneHourOut + 12 * MINUTE,
                "extending a one-hour sentence by ten minutes set the deadline ten minutes from now instead of "
                        + "keeping the hour that was left: the player serves a shorter sentence than the one they "
                        + "were already given, while the reply says it was extended");
    }

    /**
     * The same extension under the other clock. With {@code jail-online-time: true} the parse that decides the
     * sentence starts its calendar at the epoch, so it answers the sentence's length rather than a deadline — and a
     * fix that reads it as a deadline lands the new expiry in the past and resets the online clock to a negative
     * number, which releases the prisoner instead of extending them.
     */
    @Test
    public void extendingASentenceAddsTheTimeUnderTheOnlineClockToo() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailOnlineExtendTarget");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.togglejail, "jailOnlineExtendTarget", "cell", "1h");
        assertTrue(user.isJailed(), "the fixture did not jail the player, so the extension below proves nothing");
        final long timeoutBefore = user.getJailTimeout();
        final long onlineBefore = user.getOnlineJailedTime();

        this.setJailOnlineTime(true);
        try {
            this.runAsConsole(this.togglejail, "jailOnlineExtendTarget", "cell", "5m");
        } finally {
            this.setJailOnlineTime(false);
        }

        assertTrue(user.isJailed(),
                "extending a sentence with jail-online-time on released the prisoner: the sentence's length was read "
                        + "as a deadline, so the new expiry landed in the past");
        assertTrue(user.getJailTimeout() > timeoutBefore,
                "extending a sentence with jail-online-time on moved the expiry backwards (" + user.getJailTimeout()
                        + " after " + timeoutBefore + "): the parse under that clock is a length, not a deadline");
        assertTrue(user.getOnlineJailedTime() > onlineBefore,
                "extending a sentence with jail-online-time on reset the play-time clock instead of adding to it ("
                        + user.getOnlineJailedTime() + " after " + onlineBefore + ")");
    }

    /**
     * {@code /togglejail <player>} without a cell asks the store to pick one, and the store can only pick when it
     * holds exactly one. Every other count walked out of the command through {@code break mainCommand} in silence:
     * the sender got no sentence, no refusal and no hint, and the GUI's player-page row — which sends the player and
     * nothing else — looked broken rather than refused. A refusal has to name what it could not do.
     */
    @Test
    public void jailWithoutACellSaysThereIsNoCellToPick() throws Exception {
        final PlayerMock target = this.player("jailNoCellsTarget");

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole(this.togglejail, "jailNoCellsTarget"));

        assertEquals("noJailsDefined", thrown.getTlKey(),
                "/togglejail <player> with no jail defined answered nothing at all: if the unnamed path still leaves the "
                        + "command without a message, an admin sees a command that does nothing");
        assertEquals(this.plain(this.expected("noJailsDefined")), this.plain(thrown.getMessage()),
                "the refusal for a server with no jails read as something other than the fact the sender needs");
        assertFalse(this.ess.getUser(target).isJailed(),
                "a player was jailed by a command that could not pick a cell");
    }

    @Test
    public void jailWithoutACellNamesThePlayersItCannotChooseBetween() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        this.ess.getJails().setJail("yard", this.at(-20, 64, 4));
        final PlayerMock target = this.player("jailTwoCellsTarget");

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole(this.togglejail, "jailTwoCellsTarget"));

        assertEquals("jailNameRequired", thrown.getTlKey(),
                "/togglejail <player> on a server holding two jails answered nothing: the sender has to be told that the "
                        + "cell is missing from their command, or the GUI row that sends only a player looks broken");
        assertEquals(this.plain(this.expected("jailNameRequired", "jailTwoCellsTarget", 2)),
                this.plain(thrown.getMessage()),
                "the refusal did not name the player and the count the sender has to choose among");
        assertFalse(this.ess.getUser(target).isJailed(),
                "a player was jailed into a cell the sender never named");
    }

    /**
     * The number an owner who pays for extra time wants back is the sentence the prisoner now serves, not the slice
     * that was bought. The reply named the extension, so {@code /jail Steve cell 10m} against an hour still to serve
     * answered "Jail time extended to 10 minutes" while the prisoner held seventy — the same lie the broadcast key
     * {@code jailNotifySentenceExtended} tells, since it reads "extended to {1}" and was handed the extension too.
     */
    @Test
    public void extendingASentenceNamesTheSentenceThePrisonerNowServes() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailExtendTotalTarget");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.togglejail, "jailExtendTotalTarget", "cell", "1h");
        assertTrue(user.isJailed(), "the fixture did not jail the player, so the extension below proves nothing");
        this.collectConsoleMessages();

        this.runAsConsole(this.togglejail, "jailExtendTotalTarget", "cell", "10m");

        // The rendering puts its colour code between "to" and the number, so the sentence has to be compared without
        // the codes: " §c1 hour" is not " 1 hour".
        final String said = this.plain(this.collectConsoleMessages());
        assertTrue(said.contains(" 1 " + this.plain(this.expected("hour"))),
                "extending a one-hour sentence by ten minutes did not answer with the sentence the prisoner now "
                        + "serves, which is an hour and a bit: the reply named only the ten minutes bought. The "
                        + "console read: " + said);
    }

    @Test
    public void jailWithNoTimeForAPlayerAlreadyInTheCellNamesTheCellInsteadOfADateError() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailNoTimeTarget");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.togglejail, "jailNoTimeTarget", "cell");
        assertTrue(user.isJailed(), "the fixture did not jail the player, so the repeat below proves nothing");
        this.collectConsoleMessages();

        this.runAsConsole(this.togglejail, "jailNoTimeTarget", "cell");

        final String said = this.collectConsoleMessages();
        assertTrue(said.contains(this.expected("jailAlreadyIncarcerated", "cell")),
                "/jail <player> <cell> with no time did not say the player is already in that cell: the date parser "
                        + "was handed the empty argument, so an admin checking where a prisoner is serving got a date "
                        + "error instead. The console read: " + said);
        assertFalse(said.contains(this.expected("illegalDate")),
                "/jail <player> <cell> with no time still answers with a date error: " + said);
    }

    /**
     * With {@code teleport-when-freed} off nobody moves, so no teleport future exists to report the release from
     * and the sender used to be told nothing at all about a release that did happen.
     */
    @Test
    public void releasingAPlayerWithTeleportWhenFreedOffStillTellsTheSender() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailReleaseOffTarget");
        final User user = this.ess.getUser(target);
        this.runAsConsole(this.togglejail, "jailReleaseOffTarget", "cell");
        assertTrue(user.isJailed(), "the fixture did not jail the player, so the release below proves nothing");

        this.setTeleportWhenFreePolicy(ISettings.TeleportWhenFreePolicy.OFF);
        try {
            this.collectConsoleMessages();

            this.runAsConsole(this.togglejail, "jailReleaseOffTarget");

            assertFalse(user.isJailed(), "the fixture did not release the player, so the notice below proves nothing");
            assertTrue(this.collectConsoleMessages().contains(this.expected("jailReleased", user.getName())),
                    "/unjail released the player and told the sender nothing because no teleport was issued: a "
                            + "release is a release whether or not the plugin moves the player");
        } finally {
            this.setTeleportWhenFreePolicy(ISettings.TeleportWhenFreePolicy.BACK);
        }
    }

    /**
     * `/tpoffline` said "Teleporting to world 10 64 10" and then asked the server to move the player, so a teleport a
     * protection plugin or a combat tag cancelled left the announcement standing: the player was told where they were
     * going and never went. `/bottom` announces from the future (`Commandbottom`), and this is the same seam.
     */
    @Test
    public void aRefusedOfflineTeleportNeverSaysItIsTeleporting() throws Exception {
        final PlayerMock target = this.player("offlineTeleportTarget");
        final User targetUser = this.ess.getUser(target);
        targetUser.setLogoutLocation(this.at(10.0, 64.0, 10.0));
        target.disconnect();

        final PlayerMock sender = this.player("offlineTeleportSender", "essence.tpoffline");
        this.teleportBlocker.block(sender.getName());
        this.collectMessages(sender);

        // A permission gate answers false for every node while Essence.TESTING is set, so the command would be
        // refused before it ever reached the teleport and the case would prove nothing about the announcement.
        Essence.TESTING = false;
        try {
            this.server.dispatchCommand(sender, "tpoffline offlineTeleportTarget");
        } finally {
            Essence.TESTING = true;
        }

        final String said = this.collectMessages(sender);
        assertFalse(said.contains(this.expected("teleporting", this.world.getName(), 10, 64, 10)),
                "the player was told where they were going before the server had agreed to move them: " + said);
        assertTrue(said.contains(this.expected("teleportRefused")),
                "the refused offline teleport told the player nothing about staying where they are: " + said);
    }

    /**
     * The join listener hands the jail teleport a future and used to say "you are jailed" from it without reading
     * the answer, so a player the server would not move was told they were serving a sentence in a cell they were
     * not standing in.
     */
    @Test
    public void aRefusedJailTeleportOnJoinDoesNotCallThePlayerJailed() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailJoinTarget");
        final User user = this.ess.getUser(target);
        user.setJailed(true);
        user.setJail("cell");
        user.setJailTimeout(System.currentTimeMillis() + 60 * MINUTE);
        user.setOnlineJailedTime(0);
        this.teleportBlocker.block(target.getName());
        this.collectMessages(target);

        this.server.getPluginManager().callEvent(new PlayerJoinEvent(target, "joined"));

        final String said = this.collectMessages(target);
        assertFalse(said.contains(this.expected("jailMessage")),
                "a player whose jail teleport was refused was still told 'you do the crime, you do the time' while "
                        + "standing wherever they joined: the join listener has to read the teleport's answer");
        assertTrue(said.contains(this.expected("teleportRefused")),
                "the refused jail teleport told the player nothing at all about staying where they are: " + said);
    }

    @Test
    public void aJailWhoseWorldIsNotLoadedOnJoinNamesTheWorld() throws Exception {
        final WorldMock gone = this.server.addSimpleWorld("jailJoinGoneWorld");
        this.ess.getJails().setJail("goneCell", new Location(gone, 4.5, 64.0, 4.5));
        assertTrue(this.server.removeWorld(gone), "the world under test has to be gone for this case to mean anything");
        final PlayerMock target = this.player("jailJoinGoneTarget");
        final User user = this.ess.getUser(target);
        user.setJailed(true);
        user.setJail("goneCell");
        user.setJailTimeout(System.currentTimeMillis() + 60 * MINUTE);
        user.setOnlineJailedTime(0);
        this.collectMessages(target);

        this.server.getPluginManager().callEvent(new PlayerJoinEvent(target, "joined"));

        final String said = this.collectMessages(target);
        assertFalse(said.contains(this.expected("jailMessage")),
                "a player whose cell is in a world that is not loaded was told they are in jail: " + said);
        assertTrue(said.contains(this.expected("worldNotLoaded", "jailJoinGoneWorld")),
                "the player was not told which world their cell is in, so they cannot ask an admin to load it: " + said);
    }

    @Test
    public void jailsListsTheDefinedCells() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        this.ess.getJails().setJail("yard", this.at(-20, 64, 4));

        this.runAsConsole(this.jails);

        final String messages = this.collectConsoleMessages();
        assertTrue(messages.contains("cell") && messages.contains("yard"),
                "/jails did not list the defined cells: if Commandjails stopped reading Jails#getList, an admin has no way to find the name /jail expects; messages were: " + messages);
    }

    @Test
    public void jailsSaysSoWhenNoCellIsDefined() throws Exception {
        this.runAsConsole(this.jails);

        assertTrue(this.collectConsoleMessages().contains(this.expected("noJailsDefined")),
                "/jails answered an empty store with something other than noJailsDefined: if Commandjails stopped checking getCount() == 0, a fresh server prints an empty list instead of telling the admin to create a jail");
    }

    @Test
    public void jailedPlayersListsWhoIsServing() throws Exception {
        final PlayerMock target = this.player("jailedListed");
        this.ess.getUser(target).setJailed(true);
        this.ess.getUser(target).setJail("cell");

        this.runAsConsole(this.jailedPlayers);

        final String messages = this.collectConsoleMessages();
        assertTrue(messages.contains("jailedListed"),
                "/jailedplayers did not name a jailed player: if Commandjailedplayers stopped reading Essence#getJailedPlayers, an admin cannot see who is inside; messages were: " + messages);
    }

    @Test
    public void jailedPlayersSaysSoWhenNobodyIsJailed() throws Exception {
        this.runAsConsole(this.jailedPlayers);

        assertTrue(this.collectConsoleMessages().contains(this.expected("jailedPlayersEmpty")),
                "/jailedplayers answered an empty store with something other than jailedPlayersEmpty: if Commandjailedplayers stopped checking for an empty list, the admin sees a heading with no names and cannot tell that from a broken listing");
    }

    @Test
    public void setjailStoresTheSendersLocationAndDeljailRemovesIt() throws Exception {
        final PlayerMock builder = this.player("jailSetter");
        builder.teleport(this.at(4.5, 65.0, -7.5));

        this.setjail.run(this.server, this.ess.getUser(builder), "setjail", new String[]{"cell"});

        final Location stored = this.ess.getJails().getJail("cell");
        this.assertSameBlock(this.at(4.5, 65.0, -7.5), stored,
                "/setjail did not store the location the admin was standing on: if Commandsetjail stopped passing user.getLocation() to Jails#setJail, every /jail sends players to a stale or zeroed location");

        this.runAsConsole(this.deljail, "cell");

        assertEquals(0, this.ess.getJails().getCount(),
                "/deljail left the cell in the store: if Commanddeljail stopped calling Jails#removeJail, the name survives and /jail still finds a cell the admin believes they deleted");
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.ess.getJails().getJail("cell"));
        assertEquals("jailNotExist", thrown.getTlKey(),
                "/deljail removed the name from the list but the stored location is still readable: if Jails#removeJail only dropped the map entry without clearing the configuration node, a reload brings the jail back");
    }

    /**
     * The stored spelling is the identity: {@code Jails#setJail} lowercases the name, so {@code /jails} and
     * {@code /togglejail} know the cell as {@code market} whatever was typed. A reply that echoed the typed spelling
     * put two names for one cell in two consecutive messages — "Jail Market has been set", then "market" — and left an
     * admin typing {@code /togglejail Steve Castle} against a cell the store has never heard of.
     */
    @Test
    public void setjailAnswersWithTheSpellingTheStoreHolds() throws Exception {
        final PlayerMock builder = this.player("jailSpelling");
        builder.teleport(this.at(4.5, 65.0, -7.5));
        this.collectMessages(builder);

        this.setjail.run(this.server, this.ess.getUser(builder), "setjail", new String[]{"Market"});

        final String said = this.collectMessages(builder);
        assertTrue(said.contains(this.expected("jailSet", "market")),
                "/setjail answered with a spelling the store does not hold: the reply has to name the cell the way "
                        + "/jails and /togglejail know it. The sender read: " + said);
        assertFalse(said.contains("Market"),
                "/setjail echoed the name as it was typed while the store holds the lowercased one: " + said);
        this.runAsConsole(this.jails);
        final String listed = this.collectConsoleMessages();
        assertTrue(listed.contains("market"),
                "/jails did not list the cell this case created, so the reply was never compared with the store: "
                        + listed);
    }

    /**
     * A cell only exists once {@code jail.yml} holds it. The store used to publish the cell first and write second, so
     * a write the disk refused left {@code /jails} listing a cell and {@code /togglejail} accepting it while the next
     * load had nothing — and the sender was told the jail had been set.
     *
     * <p>The refusal is real rather than stubbed: {@code jail.yml} is replaced by a directory, so no writer can put
     * bytes at that path. The case then asserts both halves of the defect — the store never served the cell, and the
     * sender heard that it was not created.</p>
     */
    @Test
    public void aSetJailWhoseWriteIsRefusedIsNeitherServedNorReportedAsSet() throws Exception {
        final PlayerMock builder = this.player("jailWriteRefused", "essence.setjail");
        builder.teleport(this.at(4.5, 65.0, -7.5));
        final File jailYml = new File(this.ess.getDataFolder(), "jail.yml");
        EssenceConfiguration.flushPendingWrites();
        this.ess.getJails().reloadConfig();
        assertEquals(0, this.ess.getJails().getCount(),
                "the fixture has to start on an empty jail store, or a cell that was already there could pass for one this call wrote");
        this.collectMessages(builder);

        final boolean testing = Essence.TESTING;
        try {
            this.replaceWithDirectory(jailYml);

            Essence.TESTING = false;
            this.dispatch(builder, "setjail", "cell");
        } finally {
            Essence.TESTING = testing;
            assertTrue(jailYml.delete(),
                    "the directory standing in for jail.yml could not be removed, so the rest of the class would run on a store it cannot write: " + jailYml);
        }

        // The refusal reaches the sender wrapped by errorWithMessage, so its own colour codes land between words that
        // the message itself does not colour. Comparing the codes compares formatting rather than wording.
        final String said = this.plain(this.collectMessages(builder));
        assertTrue(said.contains(this.plain(this.expected("jailSetFailed", "cell"))),
                "/setjail reported nothing when jail.yml could not be written: an admin sets a cell, /jails lists it, "
                        + "and the next restart forgets it. The sender read: " + said);
        assertFalse(said.contains(this.plain(this.expected("jailSet", "cell"))),
                "/setjail answered that the jail was set although the write was refused: " + said);
        assertEquals(0, this.ess.getJails().getCount(),
                "the store served a cell the file never got: /jails would list it and /togglejail would accept it until "
                        + "the next load dropped it");
        final TranslatableException lookup = assertThrows(TranslatableException.class,
                () -> this.ess.getJails().getJail("cell"));
        assertEquals("jailNotExist", lookup.getTlKey(),
                "a cell whose write was refused is still readable from the store");
    }

    /**
     * The mirror of the case above, on the delete: a jail is gone only once {@code jail.yml} no longer names it. The
     * store used to drop the cell from what it serves and then hand the write to the queue, which only logs a
     * refusal, so the admin was told the jail was removed while the file still held it - and the next load brought
     * the cell back under a name the store had already forgotten.
     *
     * <p>{@code jail.yml} is replaced by a directory here too, so the refusal is the disk's rather than a stub. The
     * case then follows the cell the admin still has: it is still in the store, and {@code /togglejail} still knows
     * it.</p>
     */
    @Test
    public void aDelJailWhoseWriteIsRefusedKeepsTheCellAndTellsTheAdmin() throws Exception {
        this.writeJailYml("cell");
        this.ess.getJails().reloadConfig();
        assertEquals(1, this.ess.getJails().getCount(),
                "jail.yml did not load the cell this case deletes, so a refused delete has nothing to leave behind");
        final PlayerMock admin = this.player("jailDeleteRefused", "essence.deljail");
        final File jailYml = new File(this.ess.getDataFolder(), "jail.yml");
        this.collectMessages(admin);

        final boolean testing = Essence.TESTING;
        try {
            this.replaceWithDirectory(jailYml);

            Essence.TESTING = false;
            this.dispatch(admin, "deljail", "cell");
        } finally {
            Essence.TESTING = testing;
            assertTrue(jailYml.delete(),
                    "the directory standing in for jail.yml could not be removed, so the rest of the class would run on a store it cannot write: " + jailYml);
        }

        final String said = this.plain(this.collectMessages(admin));
        assertTrue(said.contains(this.plain(this.expected("jailDeleteFailed", "cell"))),
                "/deljail reported nothing when jail.yml could not be written, so an admin deletes a cell and finds it "
                        + "back after the next restart. The sender read: " + said);
        assertFalse(said.contains(this.plain(this.expected("deleteJail", "cell"))),
                "/deljail answered that the jail was removed although the write was refused: " + said);

        assertEquals(1, this.ess.getJails().getCount(),
                "the store dropped a cell the file still holds: /jails would stop listing it while jail.yml keeps it, and "
                        + "the next reload brings it back");
        assertNotNull(this.ess.getJails().getJail("cell"),
                "the cell a refused delete could not remove is no longer readable from the store, so /togglejail no "
                        + "longer knows a jail the file still names");

        final PlayerMock prisoner = this.player("jailDeleteRefusedPrisoner");
        this.runAsConsole(this.togglejail, "jailDeleteRefusedPrisoner", "cell");
        assertTrue(this.ess.getUser(prisoner).isJailed(),
                "/togglejail no longer enters a cell whose delete was refused, which is what the refusal promises: the "
                        + "jail is still there. The store answered with: " + this.ess.getJails().getList());
    }

    @Test
    public void deljailRefusesAnUnknownCell() throws Exception {
        this.writeJailYml("cell");
        this.ess.getJails().reloadConfig();
        assertEquals(1, this.ess.getJails().getCount(),
                "jail.yml did not load the cell the refusal below is meant to leave alone, so the case proves nothing");

        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.runAsConsole(this.deljail, "atlantis"));

        assertEquals("jailNotExist", thrown.getTlKey(),
                "/deljail no longer refuses an unknown cell with jailNotExist: if the existence check before Jails#removeJail was dropped, a mistyped name answers deleteJail and the admin believes a jail is gone");
        assertEquals(1, this.ess.getJails().getCount(),
                "/deljail removed a cell it was not asked to remove: a refused delete has to leave the store exactly as it found it");
        assertTrue(this.readJailYml().contains("cell:"),
                "/deljail rewrote jail.yml for a name that matched nothing: the file is the store a restart reads, so a refused delete must not touch it; file was: " + this.readJailYml());
    }

    /**
     * The cell is spelled {@code Spawn:} in {@code jail.yml}, the casing a hand-edited file carries, because
     * {@code Jails#removeJail} has to reach the configured key rather than the lowercased path it resolves in
     * memory. The removal is read back from the file as well as from the store: a delete that only drops the map
     * entry is undone by the next load.
     */
    @Test
    public void deljailRemovesAMixedCaseCellFromMemoryAndFromDisk() throws Exception {
        this.writeJailYml("Spawn");
        this.ess.getJails().reloadConfig();
        assertEquals(1, this.ess.getJails().getCount(),
                "jail.yml did not load its 'Spawn' cell as a jail, so the removal below proves nothing");
        assertNotNull(this.ess.getJails().getJail("spawn"),
                "the mixed-case cell is not reachable under the lowercased name, so /deljail cannot be claiming the cell it deletes");

        this.runAsConsole(this.deljail, "spawn");

        assertEquals(0, this.ess.getJails().getCount(),
                "the configured 'Spawn' cell is still in the store after /deljail: if Jails#removeJail still drops only the lowercased map entry, the configuration node survives the delete");
        final TranslatableException thrown = assertThrows(TranslatableException.class,
                () -> this.ess.getJails().getJail("spawn"));
        assertEquals("jailNotExist", thrown.getTlKey(),
                "the deleted cell is still readable: /jail would keep sending players to a cell the admin believes they deleted");

        EssenceConfiguration.flushPendingWrites();
        this.ess.getJails().reloadConfig();
        assertEquals(0, this.ess.getJails().getCount(),
                "the deleted cell came back after the store was reloaded, which is what a restart does: the delete has to clear the configured key, not only the lowercased map entry; file was: " + this.readJailYml());
        final String written = this.readJailYml();
        assertFalse(written.contains("Spawn:"),
                "/deljail reported success while jail.yml still declares the cell, so it returns on the next restart: the delete has to clear the key as it is spelled in the file; file was: " + written);
        assertTrue(this.collectConsoleMessages().contains(this.expected("deleteJail", "spawn")),
                "the sender was not told the cell was removed: if Commanddeljail stopped sending deleteJail on a successful removal, there is no way to tell success from a silent failure");
    }

    @Test
    public void deljailRemovesALowercaseCellFromMemoryAndFromDisk() throws Exception {
        this.writeJailYml("cell");
        this.ess.getJails().reloadConfig();
        assertEquals(1, this.ess.getJails().getCount(),
                "jail.yml did not load its lowercase cell, so the removal below proves nothing");

        this.runAsConsole(this.deljail, "cell");

        assertEquals(0, this.ess.getJails().getCount(),
                "a cell whose key is already lowercase survived /deljail: the configured-key lookup has to keep the ordinary spelling working");
        final String written = this.readJailYml();
        assertFalse(written.contains("cell:"),
                "a lowercase cell was removed from the store but not from jail.yml, so it returns on the next restart; file was: " + written);
        assertTrue(this.collectConsoleMessages().contains(this.expected("deleteJail", "cell")),
                "the sender was not told the lowercase cell was removed");
    }

    /**
     * A sentence the player's file refuses is not a sentence. {@code User#setJailed} and the two deadline setters
     * handed their write to a queue that only logs a refusal, so {@code /jail} told the admin a player was serving
     * time, the player was teleported into the cell, and the next start read a free player out of a file that never
     * held the flag.
     *
     * <p>The refusal is real rather than stubbed: the player's own data file is replaced by a directory, so no writer
     * can put bytes at that path.</p>
     */
    @Test
    public void aSentenceTheFileRefusesIsNeitherServedNorReportedAsGiven() throws Exception {
        this.ess.getJails().setJail("cell", this.at(10, 64, 10));
        final PlayerMock target = this.player("jailSentenceRefused");
        final User user = this.ess.getUser(target);
        final File userFile = new File(new File(this.ess.getDataFolder(), "userdata"),
                target.getUniqueId() + ".yml");
        assertFalse(user.isJailed(),
                "the fixture has to start with a free player, or the flag below could pass for one this call wrote");
        this.collectConsoleMessages();

        try {
            this.replaceWithDirectory(userFile);
            this.runAsConsole(this.togglejail, "jailSentenceRefused", "cell");
        } finally {
            assertTrue(userFile.delete(),
                    "the directory standing in for the player's data file could not be removed, so the rest of the "
                            + "class would run on a file it cannot write: " + userFile);
        }

        final String said = this.plain(this.collectConsoleMessages());
        assertFalse(user.isJailed(),
                "a sentence the file refused is served by the store, so the admin believes a player is serving time "
                        + "that the next start does not hold - /togglejail reads them as free and /jailedplayers never "
                        + "lists them");
        assertFalse(said.contains(this.plain(this.expected("playerJailed", target.getName()))),
                "/jail answered that the sentence was given although the player's file could not hold it: the sender "
                        + "read " + said);
        assertTrue(said.contains("could not be written"),
                "/jail said nothing about the refusal, so an admin whose disk is full sees a command that did nothing: "
                        + "the sender has to hear which write failed. The sender read " + said);
    }

    // ---------------------------------------------------------------- warn

    /**
     * A warning the disk refuses to write is not a warning. Before this, {@code Warnings#add} published it and handed
     * the write to a queue that only logs a refusal, so `/warn` told the operator it had issued one that
     * {@code warn.yml} never held and the next restart dropped.
     *
     * <p>The refusal is the disk's, not a stub: the plugin's data folder is made read-only for the command and put
     * back afterwards.</p>
     */
    @Test
    public void warnRefusesToRecordAWarningTheFileWouldNotKeep() throws Exception {
        final PlayerMock target = this.player("warnUnwritten");

        final File folder = this.ess.getDataFolder();
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(folder.toPath());
        try {
            Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"));
            assertThrows(TranslatableException.class, () -> this.runAsConsole(this.warn, target.getName(), "griefing"),
                    "/warn answered as though it had recorded a warning that warn.yml could not hold");
        } finally {
            Files.setPosixFilePermissions(folder.toPath(), original);
        }

        assertTrue(this.ess.getWarnings().get(target.getName()).isEmpty(),
                "a warning the disk refused is served by the store, so /warn list shows it until a restart silently drops it");
    }

    /**
     * A clear the disk refuses has not happened. Before this, {@code Warnings#clear} dropped the warnings from the
     * served store and handed the write to a queue that only logs a refusal, so `/warn clear` reported "3 cleared"
     * while {@code warn.yml} kept all three and the next start brought them back.
     *
     * <p>The refusal is the disk's, not a stub: the plugin's data folder is made read-only for the command and put
     * back afterwards.</p>
     */
    @Test
    public void warnClearRefusesAClearTheFileWouldNotKeep() throws Exception {
        final PlayerMock target = this.player("warnUnclearable");
        this.ess.getWarnings().add(target.getName(), "console", "griefing");
        assertEquals(1, this.ess.getWarnings().get(target.getName()).size(),
                "the fixture's warning did not reach the store, so the refused clear below proves nothing");

        final File folder = this.ess.getDataFolder();
        final Set<PosixFilePermission> original = Files.getPosixFilePermissions(folder.toPath());
        try {
            Files.setPosixFilePermissions(folder.toPath(), PosixFilePermissions.fromString("r-xr-xr-x"));
            assertThrows(TranslatableException.class, () -> this.runAsConsole(this.warn, "clear", target.getName()),
                    "/warn clear answered as though it had cleared warnings that warn.yml could not drop");
        } finally {
            Files.setPosixFilePermissions(folder.toPath(), original);
        }

        assertEquals(1, this.ess.getWarnings().get(target.getName()).size(),
                "a refused /warn clear dropped the warning from the store, so the operator believes it is gone while warn.yml still holds it");
    }

    /**
     * The owner is spelled {@code Steve:} in {@code warn.yml}, the casing a hand-edited file carries because
     * {@code Warnings#add} stores the lowercased name. The clear has to reach the configured key, and the removal is
     * read back from the file and through a reload as well as from the store: a clear that only drops the map entry is
     * undone by the next load.
     */
    /**
     * A hand-edited file that spells one player twice is read as one player's warnings, and a warning added after
     * that lands in the spelling the file already uses.
     *
     * <p>{@code Warnings#clear} resolves the configured key case-insensitively and {@code Warnings#add} writes
     * {@code "warnings." + key} with the lowercased name, so the two writers disagree about which section is the
     * player's. A file can come to hold both spellings because the admin edited it, or because an older {@code /warn}
     * wrote the lowercased section beside the one that was there. Making the writes agree while the reader still
     * keeps whichever section the map reached last would leave the record half-visible.</p>
     */
    @Test
    public void aWarnYmlWithBothSpellingsIsOnePlayersRecord() throws Exception {
        this.writeWarnYmlBody("warnings:\n"
            + "  Steve:\n  - '" + WARN_RECORD + "'\n"
            + "  steve:\n  - '1700000001000;console;spamming'\n");
        this.ess.getWarnings().reloadConfig();

        final List<Warnings.Warning> loaded = this.ess.getWarnings().get("Steve");
        assertEquals(2, loaded.size(),
            "warn.yml spells one player twice and the store served " + loaded.size() + " of the two warnings: both "
                + "sections are that player's record, so a reader that keeps whichever the map reached last hides the "
                + "other from /warn list while the file still holds it");

        this.runAsConsole(this.warn, "Steve", "griefing again");

        final String written = this.readWarnYml();
        assertTrue(written.contains("Steve:"),
            "the add dropped the spelling the file used, so an admin who edits 'Steve:' stops being read. warn.yml "
                + "now reads:\n" + written);
        assertFalse(written.contains("steve:"),
            "the add wrote a second section under the lowercased name, so one of the two lists shadows the other on "
                + "the next load. warn.yml now reads:\n" + written);
        assertTrue(written.contains(WARN_RECORD),
            "the record the admin wrote was restamped or reordered by an add that had nothing to say about it. "
                + "warn.yml now reads:\n" + written);

        this.ess.getWarnings().reloadConfig();
        assertEquals(3, this.ess.getWarnings().get("steve").size(),
            "after the add the same player has a different number of warnings once the file is read again, so the "
                + "record the store served was not the record the file held: " + this.ess.getWarnings().get("steve").size());
    }

    @Test
    public void warnClearRemovesAMixedCaseEntryFromMemoryAndFromDisk() throws Exception {
        this.writeWarnYml("Steve", WARN_RECORD);
        this.ess.getWarnings().reloadConfig();
        assertEquals(1, this.ess.getWarnings().get("steve").size(),
                "warn.yml did not load its 'Steve' entry, so the clear below proves nothing");

        this.runAsConsole(this.warn, "clear", "Steve");

        assertEquals(0, this.ess.getWarnings().get("steve").size(),
                "the configured 'Steve' entry is still in the store after /warn clear: if Warnings#clear still drops only the lowercased map entry, the entry the command was asked to clear is left in place");
        final String messages = this.collectConsoleMessages();
        assertTrue(messages.contains(this.expected("warningsCleared", this.warningOwner("Steve").getDisplayName(), 1)),
                "the sender was not told the entry was cleared: if Commandwarn#runListOrClear stopped sending warningsCleared after a real removal, there is no way to tell success from a silent failure; messages were: " + messages);

        final String written = this.readWarnYml();
        assertFalse(written.contains("Steve:"),
                "/warn clear reported success while warn.yml still declares the entry, so the warning returns on the next restart: the clear has to remove the key as the file spells it, not removeProperty(\"warnings.\" + key) on the lowercased path; file was: " + written);
        this.ess.getWarnings().reloadConfig();
        assertEquals(0, this.ess.getWarnings().get("steve").size(),
                "the cleared warnings came back after the store was reloaded, which is what a restart does: if Warnings#clear still clears the lowercased path, the configured node survives; file was: " + written);
    }

    @Test
    public void warnClearRemovesALowercaseEntryFromMemoryAndFromDisk() throws Exception {
        this.writeWarnYml("steve", WARN_RECORD);
        this.ess.getWarnings().reloadConfig();
        assertEquals(1, this.ess.getWarnings().get("Steve").size(),
                "warn.yml did not load its lowercase entry, so the clear below proves nothing");

        this.runAsConsole(this.warn, "clear", "Steve");

        assertEquals(0, this.ess.getWarnings().get("steve").size(),
                "an entry whose key is already lowercase survived /warn clear: the configured-key lookup has to keep the ordinary spelling working");
        final String written = this.readWarnYml();
        assertFalse(written.contains("steve:"),
                "a lowercase entry was cleared from the store but not from warn.yml, so it returns on the next restart; file was: " + written);
        assertTrue(this.collectConsoleMessages().contains(this.expected("warningsCleared", this.warningOwner("Steve").getDisplayName(), 1)),
                "the sender was not told the lowercase entry was cleared, so a rewrite that only finds a key the file spells differently turns this red");
    }

    @Test
    public void warnClearRefusesAnUnknownNameAndRemovesNothing() throws Exception {
        this.writeWarnYml("Steve", WARN_RECORD);
        this.ess.getWarnings().reloadConfig();
        assertEquals(1, this.ess.getWarnings().get("steve").size(),
                "warn.yml did not load its 'Steve' entry, so the refusal below is meant to leave an entry it never saw");

        this.runAsConsole(this.warn, "clear", "Alex");

        final String messages = this.collectConsoleMessages();
        assertTrue(messages.contains(this.expected("warningsNone", this.warningOwner("Alex").getDisplayName())),
                "/warn clear for a player with no warnings did not say there was nothing to clear: if Commandwarn#runListOrClear sends warningsCleared whatever Warnings#clear returned, it reports 'Cleared 0' for a name that may spell another player's entry; messages were: " + messages);
        assertEquals(1, this.ess.getWarnings().get("steve").size(),
                "/warn clear removed another player's warnings: a refusal for a name that matched nothing has to leave the store exactly as it found it");
        assertTrue(this.readWarnYml().contains("Steve:"),
                "/warn clear rewrote warn.yml for a name that matched nothing: the file is the store a restart reads, so a refused clear must not touch it; file was: " + this.readWarnYml());
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Adds a player and its user, recording both so the fixture can clear the moderation state and
     * disconnect the player afterwards. The last location is recorded the way a join does, because
     * the release from jail teleports the player back to it.
     *
     * @param name the player name, unique across the class
     * @param permissions permission nodes to grant before the player is used
     * @return the mock player
     */
    private PlayerMock player(final String name, final String... permissions) {
        final PlayerMock player = this.server.addPlayer(name);
        for (final String permission : permissions) {
            player.addAttachment(this.ess, permission, true);
        }
        final User user = this.ess.getUser(player);
        user.setLastLocation();
        this.created.add(player);
        this.createdUsers.add(user);
        return player;
    }

    @Test
    public void killCancelledByAnotherPluginTakesNothing() throws Exception {
        final PlayerMock target = this.player("killChargeTarget");
        final PlayerMock admin = this.player("killChargeAdmin", "essence.kill");
        this.damageBlocker.block(target.getName());
        this.collectMessages(admin);
        final User adminUser = this.ess.getUser(admin);
        this.setCommandCost("kill", BigDecimal.TEN);
        adminUser.setMoney(BigDecimal.valueOf(100.0D));
        final boolean testing = Essence.TESTING;
        try {
            Essence.TESTING = false;
            this.dispatch(admin, "kill", target.getName());

            assertTrue(this.collectMessages(admin).contains(this.expected("killCancelled", target.getDisplayName())),
                    "the sender was not told the damage was cancelled, so this case cannot say what the refusal cost");
            assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(adminUser.getMoney()),
                    "the staffer paid " + BigDecimal.valueOf(100.0D).subtract(adminUser.getMoney()) + " for a /kill that"
                            + " killed nobody: the balance is " + adminUser.getMoney());
        } finally {
            Essence.TESTING = testing;
            this.clearCommandCost("kill");
            this.damageBlocker.clear();
        }
    }

    /**
     * Prices one command the way {@code command-costs} does at startup, and proves the gate reads that price: the
     * shipped configuration leaves the section empty, so the cache is null until a server prices something.
     */
    @SuppressWarnings("unchecked")
    private void setCommandCost(final String command, final BigDecimal cost) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("commandCosts");
            field.setAccessible(true);
            Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
            if (costs == null) {
                costs = new HashMap<>();
                field.set(this.ess.getSettings(), costs);
            }
            costs.put(command, cost);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its command prices in a commandCosts field, so a "
                    + "priced refusal cannot be exercised", ex);
        }
        assertEquals(0, cost.compareTo(this.ess.getSettings().getCommandCost(command)),
                "the gate reads " + this.ess.getSettings().getCommandCost(command) + " for " + command
                        + ", so this case cannot say what the refusal cost");
    }

    @SuppressWarnings("unchecked")
    private void clearCommandCost(final String command) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("commandCosts");
            field.setAccessible(true);
            final Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(this.ess.getSettings());
            if (costs != null) {
                costs.remove(command);
            }
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its command prices in a commandCosts field", ex);
        }
    }

    private void runAsConsole(final EssenceCommand command, final String... args) throws Exception {
        this.run(this.console, command, command.getName(), args);
    }

    private void runAsConsoleLabeled(final EssenceCommand command, final String label, final String... args) throws Exception {
        this.run(this.console, command, label, args);
    }

    private void runAsPlayer(final PlayerMock sender, final EssenceCommand command, final String... args) throws Exception {
        this.run(new CommandSource(this.ess, sender), command, command.getName(), args);
    }

    private void run(final CommandSource source, final EssenceCommand command, final String label, final String... args) throws Exception {
        try {
            command.run(this.server, source, label, args);
        } catch (final NoChargeException refused) {
            // The dispatcher swallows this one: a command that ends in it has told the charge gate that the run was
            // worth nothing, and the sender is answered by whatever it said before throwing.
        }
    }

    /**
     * Delivers one chat line through the plugin's own chat handler and reports whether it was
     * stopped, which is the only place a mute is enforced for a player who has been silenced.
     *
     * @param speaker the player speaking
     * @return true when the line was cancelled before reaching the server
     */
    private boolean deliverChatLine(final PlayerMock speaker) {
        final Set<Player> recipients = new HashSet<>(Collections.singletonList(this.ess.getUser(speaker).getBase()));
        final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, "hello there", recipients);
        this.chat.onPlayerChat(event);
        return event.isCancelled();
    }

    /**
     * Drives the server's repeating {@link EssenceTimer} sweep the way the scheduler does, for as many passes as one
     * full cycle over the players who are online. A single pass only sweeps a budgeted slice of them — it stops once
     * it has spent its 10ms budget and resumes at the next player on the following pass — so one pass cannot be
     * assumed to have reached any particular player, while a full cycle can: no online player survives one pass per
     * player. All the passes run on one timer, so its cursor advances between them, and the loop stops as soon as
     * the target is no longer muted, which costs a passing case a single pass. The constructor is package-private,
     * so the sweep is built reflectively; a change to that constructor fails here instead of silently skipping the
     * timer.
     */
    private void sweepModerationState(final PlayerMock target) {
        final User user = this.ess.getUser(target);
        final int passes = Math.max(1, this.ess.getOnlinePlayers().size()) + 1;
        try {
            final Constructor<EssenceTimer> constructor = EssenceTimer.class.getDeclaredConstructor(IEssence.class);
            constructor.setAccessible(true);
            final EssenceTimer timer = constructor.newInstance(this.ess);
            for (int pass = 0; pass < passes && user.isMuted(); pass++) {
                timer.run();
            }
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("EssenceTimer no longer takes the plugin as its only constructor argument, so the sweep that ages mutes cannot be exercised through the timer", ex);
        }
    }

    private void assertMuteExpiry(final User user, final long earliest, final long latest, final String message) {
        final long timeout = user.getMuteTimeout();
        assertTrue(timeout >= earliest && timeout <= latest,
                message + " (stored expiry " + timeout + ", expected between " + earliest + " and " + latest + ", now " + System.currentTimeMillis() + ")");
    }

    private void assertJailExpiry(final User user, final long earliest, final long latest, final String message) {
        final long timeout = user.getJailTimeout();
        assertTrue(timeout >= earliest && timeout <= latest,
                message + " (stored expiry " + timeout + ", expected between " + earliest + " and " + latest + ", now " + System.currentTimeMillis() + ")");
    }

    private BanEntry<?> banEntry(final String name) {
        return this.server.getBanList(BanList.Type.NAME).getBanEntry(name);
    }

    /**
     * Rebuilds a user from its userdata file the way a restart does, so an assertion reads what the disk
     * holds rather than what the cached instance remembers. The write queue is drained first, for the reason
     * {@link #writeJailYml} drains it, and the rebuilt instance replaces the tracked one so the teardown
     * clears the state the disk actually has.
     * <p>
     * Draining the queue hands the save to the file writer; it does not mean the file was written, and a
     * starved worker writes it a tick or two later. The rebuild is therefore retried until the record carries
     * what the command wrote, and a wait that runs out names the file it waited on, so a save that never
     * landed reads as a save that never landed instead of as the claim the case is making.
     *
     * @param user    the cached user to rebuild
     * @param written the state the command's save has to leave in the record
     * @return the user built from the file
     */
    private User reloadFromDisk(final User user, final Predicate<User> written) {
        final PlayerMock base = (PlayerMock) user.getBase();
        final File data = new File(new File(this.ess.getDataFolder(), "userdata"), base.getUniqueId() + ".yml");
        EssenceConfiguration.flushPendingWrites();
        user.cleanup();
        final long deadline = System.currentTimeMillis() + RELOAD_TIMEOUT_MS;
        User reloaded = null;
        while (reloaded == null || !written.test(reloaded)) {
            if (System.currentTimeMillis() > deadline) {
                fail("the record " + data.getPath() + " never carried what the command wrote within "
                    + RELOAD_TIMEOUT_MS + "ms: flushPendingWrites hands the save to the writer, so a record that "
                    + "stays behind is the save that never landed, not the claim this case makes");
            }
            this.ess.getUsers().invalidate(base.getUniqueId());
            reloaded = this.ess.getUser(base);
            if (reloaded == null || !written.test(reloaded)) {
                try {
                    Thread.sleep(RELOAD_POLL_MS);
                } catch (final InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    fail("the wait for " + data.getPath() + " was interrupted before the record carried the save");
                }
            }
        }
        this.createdUsers.remove(user);
        this.createdUsers.add(reloaded);
        return reloaded;
    }

    /**
     * A jail's teleport future is finished by the library that runs the teleport, and the continuation sends to the
     * player: completed on a worker thread, that work has to be moved to the primary thread rather than run where the
     * future was completed. The sink records the thread it ran on, so the case pins the thread and not only the text.
     */
    @Test
    public void aJailContinuationCompletedOffThreadRunsOnThePrimaryThread() throws Exception {
        final boolean[] ran = new boolean[1];
        final boolean[] onPrimary = new boolean[1];
        final Thread[] ranOn = new Thread[1];
        final Runnable sink = () -> {
            ran[0] = true;
            onPrimary[0] = Bukkit.isPrimaryThread();
            ranOn[0] = Thread.currentThread();
        };

        final Thread worker = new Thread(() -> Jails.runOnPrimaryThread(this.ess, sink), "off-thread-jail-send");
        worker.start();
        worker.join();

        assertFalse(ran[0],
                "the continuation ran on the worker that completed the future: a jail's reply would then be written "
                        + "to a player's connection off the primary thread");
        this.server.getScheduler().performTicks(1L);
        assertTrue(ran[0], "the scheduled continuation never ran, so a jailed player hears nothing at all");
        assertTrue(onPrimary[0],
                "the continuation ran on " + ranOn[0].getName() + " rather than the primary thread, which is the same "
                        + "defect one tick later");

        final boolean[] inlineRan = new boolean[1];
        final boolean[] inlinePrimary = new boolean[1];
        Jails.runOnPrimaryThread(this.ess, () -> {
            inlineRan[0] = true;
            inlinePrimary[0] = Bukkit.isPrimaryThread();
        });
        assertTrue(inlineRan[0],
            "a continuation asked for on the primary thread was deferred instead of run inline, so a sentence's "
                + "answer moves a tick away from the command that gave it");
        assertTrue(inlinePrimary[0], "the inline continuation did not run on the primary thread");
    }

    /** The wording an admin or player reads for a translation key, rendered the way the sender renders it. */
    private String expected(final String key, final Object... args) {
        return this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key, args));
    }

    private String collectMessages(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    private String collectConsoleMessages() {
        final MessageTarget target = (MessageTarget) this.server.getConsoleSender();
        final StringBuilder builder = new StringBuilder();
        String message = target.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = target.nextMessage();
        }
        return builder.toString();
    }

    private Location at(final double x, final double y, final double z) {
        return new Location(this.world, x, y, z);
    }

    /**
     * Writes one cell into {@code jail.yml} by hand, under the given key spelling, and leaves the store to be
     * reloaded by the caller. A hand-edited file is the only way a cell key keeps its capitals: {@code setJail}
     * lowercases the name before it writes. The write queue is drained first, because a save still in flight would
     * otherwise land on top of this file or make the reload's {@code load()} abort, and the cell the store sees
     * would be a different one than the case names.
     *
     * @param key the key to store the cell under, spelled exactly as the file should carry it
     */
    private void writeJailYml(final String key) throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(this.ess.getDataFolder(), "jail.yml");
        final String worldName = this.world.getName();
        final String yaml = "jails:\n"
            + "  " + key + ":\n"
            + "    world: " + worldName + "\n"
            + "    world-name: " + worldName + "\n"
            + "    x: 10.5\n"
            + "    y: 64.0\n"
            + "    z: -3.5\n"
            + "    yaw: 0.0\n"
            + "    pitch: 0.0\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Reads {@code jail.yml} back from disk once the store's queued writes have run, so the case sees the file a
     * restart reads rather than one caught mid-write: {@code EssenceConfiguration#save} hands the write to a queue,
     * and a read that races it can see a truncated file and pass for the wrong reason.
     */
    private String readJailYml() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(this.ess.getDataFolder(), "jail.yml");
        final StringBuilder builder = new StringBuilder();
        for (final String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    /**
     * The user {@code /warn} resolves for a name that is not online, which is the display name the sentences
     * above are checked against.
     */
    private User warningOwner(final String name) {
        return this.ess.getUser(new OfflinePlayerStub(name, this.server));
    }

    /**
     * Writes one warning owner into {@code warn.yml} by hand, under the given key spelling, and leaves the store to be
     * reloaded by the caller. A hand-edited file is the only way an owner key keeps its capitals:
     * {@code Warnings#add} lowercases the name before it writes. The write queue is drained first, for the reason
     * {@link #writeJailYml} drains it.
     *
     * @param key the player name to store the record under, spelled exactly as the file should carry it
     * @param record one serialized warning
     */
    /** Writes a whole {@code warn.yml}, for a file that already holds more than one section. */
    private void writeWarnYmlBody(final String yaml) throws IOException {
        EssenceConfiguration.flushPendingWrites();
        Files.write(new File(this.ess.getDataFolder(), "warn.yml").toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    private void writeWarnYml(final String key, final String record) throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(this.ess.getDataFolder(), "warn.yml");
        final String yaml = "warnings:\n"
            + "  " + key + ":\n"
            + "  - '" + record + "'\n";
        Files.write(file.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
    }

    /** Reads {@code warn.yml} back from disk once the store's queued writes have run. */
    private String readWarnYml() throws IOException {
        EssenceConfiguration.flushPendingWrites();
        final File file = new File(this.ess.getDataFolder(), "warn.yml");
        final StringBuilder builder = new StringBuilder();
        for (final String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    /**
     * Runs one plugin command through the plugin's own dispatcher, so a refusal reaches the sender the way it does in
     * play instead of escaping at the call site the way a direct {@code run} does.
     *
     * @param sender the player typing the command
     * @param commandName the command, as {@code plugin.yml} declares it
     * @param args the arguments after the label
     */
    private void dispatch(final PlayerMock sender, final String commandName, final String... args) throws Exception {
        final PluginCommand command = this.server.getPluginCommand(commandName);
        assertNotNull(command, "plugin.yml no longer declares /" + commandName + ", so this case cannot dispatch it");
        this.ess.onCommand(sender, command, commandName, args);
    }

    /**
     * Replaces a file with a directory of the same name, which is the one way to make a write to that path fail
     * without stubbing the store: a directory cannot be written over.
     *
     * @param file the file standing where the store writes
     */
    private void replaceWithDirectory(final File file) {
        EssenceConfiguration.flushPendingWrites();
        assertTrue(!file.exists() || file.delete(), "the file under test could not be removed: " + file);
        assertTrue(file.mkdirs(), "a directory could not be created where the file was: " + file);
    }

    /**
     * The text without its colour codes. A message that arrives wrapped by another key — a refusal comes through
     * {@code errorWithMessage}, which prefixes "Error:" — carries its colours in different places than the sentence
     * alone does, so a raw comparison of the two compares formatting rather than wording.
     *
     * @param text what the sender read
     * @return the same text with its formatting removed
     */
    private String plain(final String text) {
        return text == null ? "" : text.replaceAll("\u00a7.", "");
    }

    private void assertSameBlock(final Location expected, final Location actual, final String message) {
        assertNotNull(actual, message);
        assertNotNull(actual.getWorld(), message + " (the location has no world)");
        assertEquals(expected.getWorld().getName(), actual.getWorld().getName(), message);
        assertEquals(expected.getBlockX(), actual.getBlockX(), message);
        assertEquals(expected.getBlockY(), actual.getBlockY(), message);
        assertEquals(expected.getBlockZ(), actual.getBlockZ(), message);
    }

    /**
     * Selects a {@link DamageEventProvider} for the class.
     *
     * <p>{@code Essence.TESTING} skips {@code ProviderFactory#finalizeRegistration()}, so {@code ess.provider}
     * answers null for every type and {@code /kill} fails on the provider rather than reaching the case. The
     * provider installed here fires the event the way the platform one does, so a listener can cancel it.</p>
     */
    @SuppressWarnings("unchecked")
    private void installDamageProvider() {
        try {
            final Field field = ProviderFactory.class.getDeclaredField("providers");
            field.setAccessible(true);
            final Map<Class<? extends Provider>, Provider> providers =
                    (Map<Class<? extends Provider>, Provider>) field.get(this.ess.getProviders());
            providers.put(DamageEventProvider.class, new EventFiringDamageProvider());
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("ProviderFactory no longer holds its selected providers in a providers field, "
                    + "so /kill cannot be exercised under MockBukkit", ex);
        }
    }

    /**
     * Sets {@code jail-online-time}, which {@code Settings} reads from its live configuration on every call, so the
     * other jail clock can be exercised without reloading the plugin.
     *
     * @param value whether a sentence is measured in play time instead of wall time
     */
    private void setJailOnlineTime(final boolean value) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("config");
            field.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) field.get(this.ess.getSettings());
            config.setProperty("jail-online-time", value);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer holds its configuration in a config field, so jail-online-time "
                    + "cannot be toggled", ex);
        }
    }

    /**
     * Sets {@code teleport-when-freed}, read from the field {@code Settings} caches the policy in once it has
     * parsed it: the policy is not looked up per call, so the field is the value the command actually reads.
     *
     * @param policy the policy the release path has to see
     */
    private void setTeleportWhenFreePolicy(final ISettings.TeleportWhenFreePolicy policy) {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("teleportWhenFreePolicy");
            field.setAccessible(true);
            field.set(this.ess.getSettings(), policy);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer caches the teleport-when-freed policy in a "
                    + "teleportWhenFreePolicy field, so a release cannot be exercised under MockBukkit", ex);
        }
    }

    /**
     * Turns on {@code force-disable-teleport-safety} for the class, read from the field {@code Settings}
     * caches it in. A MockBukkit world has no terrain, so every destination is judged unsafe and an
     * online teleport would end in the safety search instead of in the cell; a forced unsafe
     * destination is what a server with that option set does, and it keeps this file about the jail
     * commands rather than about {@code LocationUtil}.
     */
    private void forceUnsafeTeleports() {
        try {
            final Field field = this.ess.getSettings().getClass().getDeclaredField("forceDisableTeleportSafety");
            field.setAccessible(true);
            field.setBoolean(this.ess.getSettings(), true);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer caches force-disable-teleport-safety in a forceDisableTeleportSafety field, so an online jail teleport cannot reach its cell under MockBukkit", ex);
        }
    }

    /**
     * Empties the jail store between tests through {@code Jails#removeJail}, the path {@code /deljail}
     * takes in production: it clears the configuration node and saves it, so nothing is left queued to
     * recreate the cell after this and seed the next test with a jail it did not set.
     */
    private void removeAllJails() throws Exception {
        for (final String name : new ArrayList<>(this.ess.getJails().getList())) {
            this.ess.getJails().removeJail(name);
        }
        this.ess.getJails().reloadConfig();
        assertEquals(0, this.ess.getJails().getCount(),
                "the jail store still holds a cell after teardown, so the next test starts with a jail it did not set");
    }

    /**
     * Records the kicks that reach a player, so an assertion can read the reason the command sent
     * rather than only the fact that the player left.
     */
    public static class KickRecorder implements Listener {
        private final List<PlayerKickEvent> kicks = Collections.synchronizedList(new ArrayList<PlayerKickEvent>());

        @EventHandler
        public void onKick(final PlayerKickEvent event) {
            this.kicks.add(event);
        }

        public void clear() {
            this.kicks.clear();
        }

        public int size() {
            return this.kicks.size();
        }
    }

    /**
     * Records the teleport targets {@code AsyncTeleport} resolves, so an assertion can name the
     * location a command produced rather than the spot teleport safety settles on.
     */
    public static class TeleportRecorder implements Listener {
        private final List<PreTeleportEvent> preTeleports = Collections.synchronizedList(new ArrayList<PreTeleportEvent>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            this.preTeleports.add(event);
        }

        public void clear() {
            this.preTeleports.clear();
        }

        public int count() {
            return this.preTeleports.size();
        }

        public PreTeleportEvent only() {
            assertEquals(1, this.preTeleports.size(),
                    "expected exactly one teleport so its target can be read: if the command skipped the teleport entirely, there is no destination to check");
            return this.preTeleports.get(0);
        }
    }

    /**
     * Refuses the damage aimed at the players named here the way a protection plugin does — by cancelling the
     * {@link EntityDamageEvent} a {@link DamageEventProvider} fired.
     */
    public static class DamageBlocker implements Listener {
        private final Set<String> blocked = Collections.synchronizedSet(new HashSet<String>());

        @EventHandler
        public void onDamage(final EntityDamageEvent event) {
            if (event.getEntity() instanceof Player && this.blocked.contains(event.getEntity().getName())) {
                event.setCancelled(true);
            }
        }

        public void block(final String playerName) {
            this.blocked.add(playerName);
        }

        public void clear() {
            this.blocked.clear();
        }
    }

    /**
     * The damage event the platform's own provider fires, without the platform-specific constructor: a
     * {@link DamageEventProvider} is selected by {@code Essence.TESTING} for no type at all, so this stands in for
     * the one a real server chooses.
     */
    public static class EventFiringDamageProvider implements DamageEventProvider {
        @Override
        public EntityDamageEvent callDamageEvent(final Player player, final EntityDamageEvent.DamageCause cause, final double damage) {
            final EntityDamageEvent event = new EntityDamageEvent(player, cause, damage);
            player.getServer().getPluginManager().callEvent(event);
            return event;
        }
    }

    /**
     * Refuses the teleports of the players named here the way a plugin that cancels {@link PreTeleportEvent}
     * refuses one, which is the refusal {@code AsyncTeleport} reports as an unsuccessful result.
     */
    public static class TeleportBlocker implements Listener {
        private final Set<String> blocked = Collections.synchronizedSet(new HashSet<String>());

        @EventHandler
        public void onPreTeleport(final PreTeleportEvent event) {
            if (this.blocked.contains(event.getTeleportee().getBase().getName())) {
                event.setCancelled(true);
            }
        }

        public void block(final String playerName) {
            this.blocked.add(playerName);
        }

        public void clear() {
            this.blocked.clear();
        }
    }
}
