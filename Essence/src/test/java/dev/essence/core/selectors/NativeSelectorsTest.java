package dev.essence.core.selectors;

import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.Settings;
import dev.essence.core.commands.PlayerNotFoundException;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.server.TabCompleteEvent;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class NativeSelectorsTest {

    private static final String USE = "essence.selectors.use";
    private static final String ALL = "essence.selectors.all";
    private static final String RANDOM = "essence.selectors.random";
    private static final String CLOSEST = "essence.selectors.closest";
    private static final String SELF = "essence.selectors.self";

    private final Map<String, List<Player>> matches = new HashMap<>();
    private final Map<String, RuntimeException> rejections = new HashMap<>();
    private final List<String> resolvedSelectors = new ArrayList<>();
    private final List<String> dispatched = new ArrayList<>();
    private final List<String> messages = new ArrayList<>();
    /** Lines another plugin cancelled in a re-dispatched preprocess event, keyed by the command text. */
    private final List<String> blocked = new ArrayList<>();
    private final List<PlayerMock> created = new ArrayList<>();
    private ServerMock server;
    private Essence ess;
    private NativeSelectors selectors;
    private MockedStatic<Bukkit> bukkit;
    private CommandSender console;

    /**
     * One server and one plugin load for the class: enabling Essence registers hundreds of
     * permissions, and doing that per test method exhausts the test worker heap.
     */
    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.selectors = new NativeSelectors(this.ess);
        this.console = this.senderWith(USE, ALL, RANDOM, CLOSEST, SELF);

        this.bukkit = Mockito.mockStatic(Bukkit.class, Mockito.CALLS_REAL_METHODS);
        final PluginManager pluginManager = Mockito.mock(PluginManager.class);
        Mockito.doAnswer(invocation -> {
            final Object event = invocation.getArgument(0);
            // A re-dispatched line arrives as the event its sender's kind produces: a preprocess event for a
            // player and a server command event for the console.
            if (event instanceof PlayerCommandPreprocessEvent) {
                final PlayerCommandPreprocessEvent preprocess = (PlayerCommandPreprocessEvent) event;
                if (this.blocked.contains(preprocess.getMessage().substring(1))) {
                    preprocess.setCancelled(true);
                }
            } else if (event instanceof ServerCommandEvent) {
                final ServerCommandEvent server = (ServerCommandEvent) event;
                if (this.blocked.contains(server.getCommand())) {
                    server.setCancelled(true);
                }
            }
            return null;
        }).when(pluginManager).callEvent(Mockito.any());
        this.bukkit.when(() -> Bukkit.getPluginManager()).thenReturn(pluginManager);
        this.bukkit.when(() -> Bukkit.dispatchCommand(Mockito.<CommandSender>any(), Mockito.anyString()))
                .thenAnswer(invocation -> {
                    this.dispatched.add(invocation.getArgument(1));
                    return true;
                });
        // Stubbed once: re-stubbing a static mock from a test runs the current answer to build
        // the verification, which would record a phantom call.
        this.bukkit.when(() -> Bukkit.selectEntities(Mockito.<CommandSender>any(), Mockito.anyString()))
                .thenAnswer(invocation -> {
                    final String selector = invocation.getArgument(1);
                    this.resolvedSelectors.add(selector);
                    final RuntimeException rejection = this.rejections.get(selector);
                    if (rejection != null) {
                        throw rejection;
                    }
                    final List<Player> found = this.matches.get(selector);
                    return found == null ? Collections.<Entity>emptyList() : new ArrayList<Entity>(found);
                });
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        this.bukkit.close();
        MockBukkit.unmock();
    }

    @BeforeEach
    public void reset() {
        this.matches.clear();
        this.rejections.clear();
        this.resolvedSelectors.clear();
        this.dispatched.clear();
        this.messages.clear();
        this.blocked.clear();
    }

    @AfterEach
    public void disconnectPlayers() {
        for (final PlayerMock player : this.created) {
            this.ess.getUser(player).setVanished(false);
            player.disconnect();
        }
        this.created.clear();
    }

    @Test
    public void testGetKind() {
        assertEquals("a", NativeSelectors.getKind("@a"));
        assertEquals("r", NativeSelectors.getKind("@R[limit=1]"));
        assertEquals("p", NativeSelectors.getKind("@p[distance=..8]"));
        assertEquals("s", NativeSelectors.getKind("@s"));
        assertNull(NativeSelectors.getKind("player"));
        assertNull(NativeSelectors.getKind("@e"));
        assertNull(NativeSelectors.getKind("@"));
    }

    @Test
    public void everySupportedHeadIsRecognisedInEitherCase() {
        assertEquals("a", NativeSelectors.getKind("@a"));
        assertEquals("p", NativeSelectors.getKind("@p"));
        assertEquals("r", NativeSelectors.getKind("@r"));
        assertEquals("s", NativeSelectors.getKind("@s"));
        assertEquals("a", NativeSelectors.getKind("@a[distance=..8]"));
        assertEquals("a", NativeSelectors.getKind("@A"));
        assertEquals("p", NativeSelectors.getKind("@P[limit=1]"));
        assertEquals("r", NativeSelectors.getKind("@R"));
        assertEquals("s", NativeSelectors.getKind("@S"));
    }

    @Test
    public void entitySelectorsAreNotOurs() {
        // @e and the 1.13 head set are left as plain command arguments, never expanded.
        assertNull(NativeSelectors.getKind("@e"));
        assertNull(NativeSelectors.getKind("@e[type=cow]"));
        assertNull(NativeSelectors.getKind("@n"));
        assertNull(NativeSelectors.getKind("@g"));
        assertNull(NativeSelectors.getKind("@d"));
        assertNull(NativeSelectors.getKind("@x"));
    }

    @Test
    public void malformedPrefixesAreNotSelectors() {
        assertNull(NativeSelectors.getKind("@"));
        assertNull(NativeSelectors.getKind(""));
        assertNull(NativeSelectors.getKind("a"));
        assertNull(NativeSelectors.getKind("@ "));
        assertNull(NativeSelectors.getKind("@1"));
        assertNull(NativeSelectors.getKind("/@a"));
    }

    @Test
    public void onlyTheSecondCharacterDecidesTheHead() {
        // Pinned as-is: "@all" is taken for @a, so Bukkit is asked about a selector only it
        // can reject. The line is then refused; it never widens to the whole server.
        assertEquals("a", NativeSelectors.getKind("@all"));
        assertEquals("r", NativeSelectors.getKind("@random"));
        assertEquals("p", NativeSelectors.getKind("@party"));
    }

    @Test
    public void testGetLabel() {
        assertEquals("home", NativeSelectors.getLabel("/home"));
        assertEquals("essencegui", NativeSelectors.getLabel("ESSENCEGUI"));
        assertEquals("essence", NativeSelectors.getLabel("/essence"));
    }

    @Test
    public void theLabelKeepsItsNamespaceAndOnlyLosesOneSlash() {
        assertEquals("essence:sudo", NativeSelectors.getLabel("/ESSENCE:Sudo"));
        assertEquals("", NativeSelectors.getLabel("/"));
        assertEquals("", NativeSelectors.getLabel(""));
        assertEquals("/home", NativeSelectors.getLabel("//home"));
    }

    /**
     * The rewritten command is handed to Bukkit.dispatchCommand, which resolves the
     * label against the command map. A leading slash is not part of any label, so a
     * player-typed command must lose it or the dispatch silently finds nothing.
     */
    @Test
    public void playerTypedCommandLosesItsLeadingSlash() {
        final String[] args = {"/sudo", "@a", "c:hello"};
        assertEquals("sudo %ESSENCE_TARGET% c:hello", NativeSelectors.buildTemplate(args, 1));
    }

    @Test
    public void consoleCommandIsUnchanged() {
        final String[] args = {"sudo", "@a", "c:hello"};
        assertEquals("sudo %ESSENCE_TARGET% c:hello", NativeSelectors.buildTemplate(args, 1));
    }

    @Test
    public void namespacedLabelKeepsItsNamespace() {
        final String[] args = {"/essence:sudo", "@a", "c:hello"};
        assertEquals("essence:sudo %ESSENCE_TARGET% c:hello", NativeSelectors.buildTemplate(args, 1));
    }

    @Test
    public void selectorInALaterArgumentIsStillReplaced() {
        final String[] args = {"/tp", "Steve", "@s"};
        assertEquals("tp Steve %ESSENCE_TARGET%", NativeSelectors.buildTemplate(args, 2));
    }

    @Test
    public void everySelectorTokenIsReplaced() {
        final String[] args = {"/tp", "@a", "@s"};
        assertEquals("tp %ESSENCE_TARGET% %ESSENCE_TARGET%",
                NativeSelectors.buildTemplate(args, Arrays.asList(1, 2)));
    }

    @Test
    public void placeholdersAreFilledInOrder() {
        assertEquals("tp Steve Alex",
                NativeSelectors.applyTargets("tp %ESSENCE_TARGET% %ESSENCE_TARGET%", Arrays.asList("Steve", "Alex")));
    }

    @Test
    public void aNameContainingThePlaceholderTextIsNotExpandedAgain() {
        assertEquals("msg %ESSENCE_TARGET% Alex",
                NativeSelectors.applyTargets("msg %ESSENCE_TARGET% %ESSENCE_TARGET%", Arrays.asList("%ESSENCE_TARGET%", "Alex")));
    }

    @Test
    public void combinePairsEveryTargetOfTheFirstGroupWithEveryTargetOfTheSecond() {
        final List<List<String>> result = NativeSelectors.combine(Arrays.asList(
                Arrays.asList("Steve", "Alex"), Collections.singletonList("spawn")));

        assertEquals(2, result.size());
        assertTrue(result.contains(Arrays.asList("Steve", "spawn")));
        assertTrue(result.contains(Arrays.asList("Alex", "spawn")));
    }

    @Test
    public void combineOfASingleGroupKeepsItsOrder() {
        final List<List<String>> result = NativeSelectors.combine(Collections.singletonList(Arrays.asList("Steve", "Alex")));

        assertEquals(2, result.size());
        assertEquals(Collections.singletonList("Steve"), result.get(0));
        assertEquals(Collections.singletonList("Alex"), result.get(1));
    }

    @Test
    public void combinationCountMultipliesTheGroups() {
        assertEquals(2L, NativeSelectors.countCombinations(Collections.singletonList(Arrays.asList("Steve", "Alex"))));
        assertEquals(6L, NativeSelectors.countCombinations(Arrays.asList(
                Arrays.asList("Steve", "Alex"), Arrays.asList("a", "b", "c"))));
    }

    @Test
    public void aConsoleAtAllRunsTheCommandOncePerOnlinePlayer() {
        final PlayerMock steve = this.player("Steve");
        final PlayerMock alex = this.player("Alex");
        this.willMatch("@a", steve, alex);

        assertTrue(this.consoleRuns("sudo @a c:hello"));

        assertEquals(Collections.singletonList("@a"), this.resolvedSelectors);
        assertEquals(Arrays.asList("sudo Steve c:hello", "sudo Alex c:hello"), this.dispatched);
        assertEquals(Collections.singletonList("§aEssence: command applied to 2 players."), this.messages);
    }

    @Test
    public void aSingleTargetRunsTheCommandOnceAndSaysNothing() {
        final PlayerMock steve = this.player("Steve");
        this.willMatch("@p", steve);

        assertTrue(this.consoleRuns("sudo @p c:hello"));

        assertEquals(Collections.singletonList("@p"), this.resolvedSelectors);
        assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched);
        assertTrue(this.messages.isEmpty());
    }

    @Test
    public void everySupportedHeadFromConsoleIsExpanded() {
        final PlayerMock steve = this.player("Steve");
        for (final String selector : Arrays.asList("@a", "@p", "@r", "@s")) {
            this.matches.clear();
            this.resolvedSelectors.clear();
            this.dispatched.clear();
            this.messages.clear();
            this.willMatch(selector, steve);

            assertTrue(this.consoleRuns("sudo " + selector + " c:hello"), selector);
            assertEquals(Collections.singletonList(selector), this.resolvedSelectors, selector);
            assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched, selector);
        }
    }

    @Test
    public void anUppercaseHeadIsExpanded() {
        final PlayerMock steve = this.player("Steve");
        this.willMatch("@A", steve);

        assertTrue(this.consoleRuns("sudo @A c:hello"));

        assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched);
    }

    @Test
    public void everyFilterArgumentIsHandedToBukkitUnchanged() {
        // NativeSelectors parses no filter itself: distance, limit, type, name, gamemode and
        // sort reach Bukkit exactly as typed, which is where vanilla syntax is decided.
        final PlayerMock steve = this.player("Steve");
        final String selector = "@a[distance=..8,limit=2,type=player,name=Steve,gamemode=creative,sort=nearest]";
        this.willMatch(selector, steve);

        assertTrue(this.consoleRuns("sudo " + selector + " c:hello"));

        assertEquals(Collections.singletonList(selector), this.resolvedSelectors);
        assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched);
    }

    @Test
    public void anUnknownFilterArgumentIsNeitherDroppedNorRepaired() {
        final PlayerMock steve = this.player("Steve");
        this.willMatch("@a[bogus=1]", steve);

        assertTrue(this.consoleRuns("sudo @a[bogus=1] c:hello"));

        assertEquals(Collections.singletonList("@a[bogus=1]"), this.resolvedSelectors);
        assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched);
    }

    @Test
    public void anUnterminatedFilterIsRefusedBeforeBukkitSeesIt() {
        assertTrue(this.consoleRuns("sudo @a[limit=1 c:hello"));

        assertEquals(Collections.singletonList("§cEssence: invalid target selector."), this.messages);
        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aSelectorBukkitRejectsIsReportedAndRunsNothing() {
        final String selector = "@a[nonsense]";
        this.rejections.put(selector, new IllegalArgumentException("Unknown selector argument"));

        assertTrue(this.consoleRuns("sudo " + selector + " c:hello"));

        assertEquals(Arrays.asList(
                "§cEssence: Unknown selector argument",
                "§cEssence: no player matched " + selector + "."), this.messages);
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aSelectorThatMatchesNobodyIsRefusedRatherThanPassedOn() {
        // The dangerous failure would be widening to everyone on a bad result; pinned: cancelled.
        assertTrue(this.consoleRuns("sudo @a c:hello"));

        assertEquals(Collections.singletonList("§cEssence: no player matched @a."), this.messages);
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aVanishedPlayerIsNeverTargeted() {
        final PlayerMock steve = this.player("Steve");
        this.willMatch("@a", steve);
        this.ess.getUser(steve).setVanished(true);

        assertTrue(this.consoleRuns("sudo @a c:hello"));

        assertEquals(Collections.singletonList("§cEssence: no player matched @a."), this.messages);
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aPlayerBukkitReturnsTwiceIsTargetedOnce() {
        final PlayerMock steve = this.player("Steve");
        this.willMatch("@a", steve, steve);

        assertTrue(this.consoleRuns("sudo @a c:hello"));

        assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched);
    }

    @Test
    public void aSenderWithoutAnySelectorNodeIsToldWhichOneItNeeds() {
        final ServerCommandEvent event = new ServerCommandEvent(this.senderWith(), "sudo @a c:hello");

        this.selectors.onServerCommand(event);

        assertTrue(event.isCancelled());
        assertEquals(Collections.singletonList(this.noPerm(ALL)), this.messages);
        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aSenderWithoutTheAllPermissionIsToldWhichNodeItNeeds() {
        final ServerCommandEvent event = new ServerCommandEvent(
                this.senderWith(USE, RANDOM, CLOSEST, SELF), "sudo @a c:hello");

        this.selectors.onServerCommand(event);

        assertTrue(event.isCancelled());
        assertEquals(Collections.singletonList(this.noPerm(ALL)), this.messages);
        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    /**
     * The reported symptom: a player without the node ran `/mute @a hi`, the selector was
     * left in the line, and the command took it for a player name. `matchUser` cannot
     * resolve it (pinned below), so the command answered about a player named "@a" —
     * "Player not found." where it reports the lookup, its offline stub where it catches.
     * The line is refused here and the denial names the node.
     */
    @Test
    public void aPlayerWithoutTheNodeIsDeniedByNameInsteadOfPlayerNotFound() {
        final PlayerMock steve = this.player("Steve");

        assertTrue(this.playerRuns(steve, "/mute @a hi"));

        steve.assertSaid(this.noPerm(ALL));
        steve.assertNoMoreSaid();
        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    /**
     * Why the fall-through read as a missing player: matchUser has no selector knowledge and
     * is handed "@a" as a name. It still rejects that, so the fix is to stop reaching it.
     */
    @Test
    public void theRawSelectorIsWhatTheCommandLayerCannotFind() {
        assertThrows(PlayerNotFoundException.class,
                () -> this.ess.matchUser(this.server, null, "@a", false, false));
    }

    @Test
    public void everySelectorNodeIsStaffOnlyByDefault() {
        // Pinned: plugin.yml declares use/all/random/closest/self with default: op, so a stock
        // server grants them to nobody but operators. A permission plugin can still grant them.
        final PlayerMock steve = this.player("Steve");
        this.willMatch("@a", steve);

        assertTrue(this.playerRuns(steve, "/sudo @a c:hello"));

        steve.assertSaid(this.noPerm(ALL));
        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aGrantedPlayerStillRunsSelectors() {
        // Staff-only is a default, not a removal: an explicit grant behaves as it always did.
        final PlayerMock steve = this.player("Steve", USE, ALL);
        this.willMatch("@a", steve);

        assertTrue(this.playerRuns(steve, "/sudo @a c:hello"));

        assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched);
        steve.assertNoMoreSaid();
    }

    @Test
    public void oneForbiddenHeadCancelsTheWholeLine() {
        final PlayerMock steve = this.player("Steve", USE, RANDOM, CLOSEST, SELF);
        steve.addAttachment(this.ess, ALL, false);
        this.willMatch("@s", steve);

        assertTrue(this.playerRuns(steve, "/sudo @s @a c:hello"));

        steve.assertSaid(this.noPerm(ALL));
        assertTrue(this.resolvedSelectors.isEmpty(), "nothing is resolved for the allowed head either");
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aPlainPOrSFromAPlayerIsLeftToEssence() {
        // @p/@s without filters are resolved by matchUser for a player, so no selector node
        // gates them and the denial must not swallow that path.
        final PlayerMock steve = this.player("Steve");

        assertFalse(this.playerRuns(steve, "/sudo @p c:hello"));
        assertFalse(this.playerRuns(steve, "/sudo @s c:hello"));

        steve.assertNoMoreSaid();
        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aFilteredPWithoutTheClosestNodeIsDenied() {
        final PlayerMock steve = this.player("Steve");

        assertTrue(this.playerRuns(steve, "/sudo @p[distance=..8] c:hello"));

        steve.assertSaid(this.noPerm(CLOSEST));
        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void aFilteredPFromAPlayerIsExpandedHere() {
        final PlayerMock steve = this.player("Steve", USE, CLOSEST);
        this.willMatch("@p[distance=..8]", steve);

        assertTrue(this.playerRuns(steve, "/sudo @p[distance=..8] c:hello"));

        assertEquals(Collections.singletonList("@p[distance=..8]"), this.resolvedSelectors);
        assertEquals(Collections.singletonList("sudo Steve c:hello"), this.dispatched);
    }

    @Test
    public void anUnsupportedHeadFromAPlayerIsNotCancelled() {
        final PlayerMock steve = this.player("Steve");

        assertFalse(this.playerRuns(steve, "/sudo @e[type=cow] c:hello"));
        assertFalse(this.playerRuns(steve, "/sudo @ c:hello"));
        assertFalse(this.playerRuns(steve, "/sudo @everyone c:hello"));

        assertTrue(this.resolvedSelectors.isEmpty());
    }

    @Test
    public void aDeniedCommandKeepsTheSelectorAsText() {
        assertFalse(this.consoleRuns("bossbar @a c:hello"));

        assertTrue(this.resolvedSelectors.isEmpty());
        assertTrue(this.dispatched.isEmpty());
    }

    @Test
    public void theDenyListIsMatchedAfterTheNamespaceIsRemoved() {
        assertFalse(this.consoleRuns("essence:bossbar @a c:hello"));

        assertTrue(this.resolvedSelectors.isEmpty());
    }

    @Test
    public void anotherPluginsCommandIsLeftAloneByDefault() {
        assertFalse(this.consoleRuns("someotherplugin @a c:hello"));

        assertTrue(this.resolvedSelectors.isEmpty());
    }

    @Test
    public void twoSelectorsRunTheCommandOncePerCombination() {
        final PlayerMock steve = this.player("Steve");
        final PlayerMock alex = this.player("Alex");
        final PlayerMock guard = this.player("Guard");
        this.willMatch("@a", steve, alex);
        this.willMatch("@r", guard);

        assertTrue(this.consoleRuns("sudo @a @r c:hello"));

        assertEquals(Arrays.asList("sudo Steve Guard c:hello", "sudo Alex Guard c:hello"), this.dispatched);
        assertEquals(Collections.singletonList("§aEssence: command applied 2 times."), this.messages);
    }

    @Test
    public void aLineThatWouldExceedTheDispatchLimitIsRefused() {
        final PlayerMock steve = this.player("Steve");
        final PlayerMock alex = this.player("Alex");
        this.willMatch("@a", steve, alex);

        final Essence stub = Mockito.spy(this.ess);
        final Settings settings = Mockito.mock(Settings.class);
        Mockito.when(settings.getSelectorDenyList()).thenReturn(Collections.<String>emptyList());
        Mockito.when(settings.getSelectorOtherPlugins()).thenReturn(Collections.<String>emptyList());
        Mockito.when(settings.getSelectorMaxDispatches()).thenReturn(1);
        Mockito.doReturn(settings).when(stub).getSettings();

        final ServerCommandEvent event = new ServerCommandEvent(this.console, "sudo @a c:hello");
        new NativeSelectors(stub).onServerCommand(event);

        assertTrue(event.isCancelled());
        assertEquals(Collections.singletonList("§cEssence: that would run the command 2 times; the limit is 1."),
                this.messages);
        assertTrue(this.dispatched.isEmpty());
    }

    /**
     * A selector head is worth nothing if a person cannot see it while typing one. The listener offers
     * {@code @a}/{@code @r}/{@code @p}/{@code @s} when the line holds a selector, and takes the stale
     * {@code *} completion away. {@code TabCompleteEvent#getBuffer()} is the whole line, so reading it
     * as the command label found no plugin command and the heads were never offered at all.
     */
    @Test
    public void typingASelectorOffersTheHeadsTheSenderMayUse() {
        final CommandSender sender = this.senderWith(USE, ALL);
        final List<String> completions = new ArrayList<>(Arrays.asList("*", "Steve"));
        final TabCompleteEvent event = new TabCompleteEvent(sender, "/sudo @", completions);

        this.selectors.onTabComplete(event);

        assertTrue(event.getCompletions().contains("@a"), "the @a head is offered: " + event.getCompletions());
        assertFalse(event.getCompletions().contains("*"), "the stale * completion is gone beside a selector");
    }

    /** The same line for a sender without the feature's node, so the case above proves the node was read. */
    @Test
    public void aSenderWithoutTheSelectorNodeIsOfferedNoHeads() {
        final CommandSender sender = this.senderWith();
        final List<String> completions = new ArrayList<>(Arrays.asList("*", "Steve"));
        final TabCompleteEvent event = new TabCompleteEvent(sender, "/sudo @", completions);

        this.selectors.onTabComplete(event);

        assertEquals(Arrays.asList("*", "Steve"), event.getCompletions(), "no selector node, no selector heads");
    }

    /**
     * The count a line reports is the commands that ran, not the lines it tried. A line whose
     * re-dispatched preprocess event another plugin cancelled never reached the command, and the sender was
     * still told the command had been applied for it.
     */
    @Test
    public void aLineAnotherPluginCancelledIsNotCountedAsApplied() {
        final PlayerMock steve = this.player("Steve");
        final PlayerMock alex = this.player("Alex");
        final PlayerMock guard = this.player("Guard");
        this.willMatch("@a", steve, alex, guard);
        this.blocked.add("sudo Alex c:hello");

        assertTrue(this.consoleRuns("sudo @a c:hello"));

        assertEquals(Arrays.asList("sudo Steve c:hello", "sudo Guard c:hello"), this.dispatched,
                "the blocked line never reached the command");
        assertEquals(Collections.singletonList("§aEssence: command applied to 2 players."), this.messages,
                "one of the three never ran, so the count is two");
    }

    /**
     * A line whose every rewritten command another plugin cancelled did nothing and said nothing: the sender ran a
     * selector command and read no reply at all, so silence was the only evidence that nothing had happened.
     */
    @Test
    public void aLineEveryPluginCancelledSaysSoInsteadOfFallingSilent() {
        final PlayerMock steve = this.player("Steve");
        final PlayerMock alex = this.player("Alex");
        this.willMatch("@a", steve, alex);
        this.blocked.add("sudo Steve c:hello");
        this.blocked.add("sudo Alex c:hello");

        assertTrue(this.consoleRuns("sudo @a c:hello"));

        assertTrue(this.dispatched.isEmpty(), "no rewritten line reached the command");
        assertEquals(Collections.singletonList(
                        "\u00a7cEssence: every one of the 2 commands was cancelled, so nothing ran."),
                this.messages,
                "the sender ran a selector command whose every command another plugin cancelled and was told "
                        + "nothing: the command did nothing and the sender cannot tell that from it having worked");
    }

    private PlayerMock player(final String name, final String... permissions) {
        final PlayerMock player = this.server.addPlayer(name);
        this.created.add(player);
        for (final String permission : permissions) {
            player.addAttachment(this.ess, permission, true);
        }
        this.ess.getUser(player);
        return player;
    }

    private CommandSender senderWith(final String... permissions) {
        final CommandSender sender = Mockito.mock(CommandSender.class);
        Mockito.when(sender.hasPermission(Mockito.anyString())).thenAnswer(
                invocation -> Arrays.asList(permissions).contains(invocation.getArgument(0)));
        Mockito.doAnswer(invocation -> {
            this.messages.add(invocation.getArgument(0));
            return null;
        }).when(sender).sendMessage(Mockito.anyString());
        return sender;
    }

    private void willMatch(final String selector, final Player... players) {
        this.matches.put(selector, new ArrayList<Player>(Arrays.asList(players)));
    }

    /** The stock noPerm wording for a node, which is what a denial must read as. */
    private String noPerm(final String node) {
        return this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral("noPerm", node));
    }

    /**
     * The feature node gates expansion the way it already gates completion. A sender who holds a per-kind node but not
     * {@code essence.selectors.use} had their selector line expanded, so the node the completions were gated on was not
     * the node the expansion was gated on.
     */
    @Test
    public void aSenderWithoutTheFeatureNodeHasASelectorRefused() {
        final PlayerMock steve = this.player("Steve");
        this.willMatch("@a", steve);
        final CommandSender sender = this.senderWith(ALL);

        assertTrue(this.senderRuns(sender, "sudo @a c:hello"));
        assertTrue(this.dispatched.isEmpty(),
                "a sender without essence.selectors.use had the line expanded: " + this.dispatched);
        assertTrue(this.resolvedSelectors.isEmpty(),
                "the selector was resolved against the server, so a target was found for a sender who may not use "
                        + "selectors at all: " + this.resolvedSelectors);
        assertEquals(1, this.messages.size(),
                "the sender has to be told once why the line did not run: " + this.messages);
        assertTrue(this.messages.get(0).contains(USE),
                "the refusal names the node that is missing, so an operator can grant it: " + this.messages);
    }

    private boolean consoleRuns(final String command) {
        final ServerCommandEvent event = new ServerCommandEvent(this.console, command);
        this.selectors.onServerCommand(event);
        return event.isCancelled();
    }

    private boolean senderRuns(final CommandSender sender, final String command) {
        final ServerCommandEvent event = new ServerCommandEvent(sender, command);
        this.selectors.onServerCommand(event);
        return event.isCancelled();
    }

    private boolean playerRuns(final PlayerMock player, final String message) {
        final PlayerCommandPreprocessEvent event = new PlayerCommandPreprocessEvent(player, message);
        this.selectors.onPlayerCommand(event);
        return event.isCancelled();
    }
}
