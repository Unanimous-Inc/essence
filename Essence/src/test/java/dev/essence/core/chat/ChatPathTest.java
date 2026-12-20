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
package dev.essence.core.chat;

import dev.essence.api.v2.events.chat.GlobalChatEvent;
import dev.essence.api.v2.events.chat.LocalChatEvent;
import dev.essence.core.Essence;
import dev.essence.core.I18n;
import dev.essence.core.Settings;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.chat.processing.AbstractChatHandler;
import dev.essence.core.chat.processing.SpigotChatEvent;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.core.metrics.MetricsCatalog;
import dev.essence.core.perm.PermissionsHandler;
import dev.essence.core.perm.impl.SuperpermsHandler;
import dev.essence.legacy.api.events.LocalChatSpyEvent;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the chat path a player's line travels on a Spigot-family server: the format applied at
 * {@code LOWEST}, the recipient filtering at {@code NORMAL}, and the submission at {@code HIGHEST}.
 *
 * <p>The lines are fired through the plugin manager rather than by calling the handler by hand, so the
 * listeners {@code ChatHandler#registerListeners} installed are the ones under test. MockBukkit is not a
 * Paper server — {@code PaperChatListenerProvider} is picked only when {@code PaperLib.isPaper()} holds —
 * so the Spigot half of the pipeline is the half that runs here; the Paper half shares
 * {@code AbstractChatHandler} and is left to a server run.</p>
 *
 * <p>MockBukkit fires the chat event but never renders it to the recipients, so a test that cares what
 * a player would read composes the line the way the server does: {@code String.format(format, displayName,
 * message)}. The broadcast itself is observed through listeners on the {@code api.v2} events.</p>
 *
 * <p>Several tests need state the shipped config does not hold — a distinctive chat format, a local
 * radius, a permission prefix. Each is written through the production object that owns it: the format
 * through the {@link EssenceConfiguration} behind {@link Settings#getChatFormat} (with its per-group
 * cache cleared), the radius through the field {@link Settings#getChatRadius} answers from, and the
 * prefix through the handler {@link PermissionsHandler} delegates to. A rename of any of those fails
 * here with a message naming it rather than silently testing nothing.</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ChatPathTest {

    /**
     * A chat format that no default in the shipped config matches, so an event carrying it proves the
     * configured format reached the formatter rather than a constant.
     */
    private static final String CONFIGURED_FORMAT = "&b[Chat] {PREFIX}{DISPLAYNAME}&f: {MESSAGE}";

    /** The configured format above after {@code FormatUtil.replaceFormat} and the placeholder pass. */
    private static final String FORMATTED_WITHOUT_PREFIX = "§r§b[Chat] %1$s§f: %2$s";

    private static final long MINUTE = 60000L;

    private final List<PlayerMock> created = new ArrayList<>();
    private final List<User> createdUsers = new ArrayList<>();

    private ServerMock server;
    private Essence ess;
    private World world;
    private BroadcastRecorder broadcasts;
    private TestPrefixes prefixes;
    private MessageAnnotator annotator;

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

        this.world = this.server.addSimpleWorld("chatWorld");
        this.writeChatFormat(CONFIGURED_FORMAT);
        this.installPrefixes();

        this.broadcasts = new BroadcastRecorder();
        this.server.getPluginManager().registerEvents(this.broadcasts, this.ess);
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        Essence.TESTING = true;
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @AfterEach
    public void resetFixtures() {
        Essence.TESTING = true;
        if (this.annotator != null) {
            HandlerList.unregisterAll(this.annotator);
            this.annotator = null;
        }
        this.broadcasts.clear();
        this.prefixes.clear();
        this.setChatRadius(0);
        for (final User user : this.createdUsers) {
            user.setMuted(false);
            user.setMuteTimeout(0);
            user.setMuteReason(null);
            user.setNickname(null);
        }
        for (final PlayerMock player : this.created) {
            player.disconnect();
        }
        this.created.clear();
        this.createdUsers.clear();
    }

    // ---------------------------------------------------------------- broadcast

    @Test
    public void aNormalMessageKeepsTheConfiguredFormatAndTheSendersDisplayName() {
        final PlayerMock speaker = this.player("chatSpeaker");
        final PlayerMock bystander = this.player("chatBystander");
        this.ess.getUser(speaker).setNickname("Fancy");

        final AsyncPlayerChatEvent event = this.say(speaker, "hello there", bystander);

        assertFalse(event.isCancelled(),
                "a plain line from an unmuted player was refused: if EssencePlayerListener#onPlayerChat or AbstractChatHandler#handleChatFormat started cancelling for a state it does not own, an ordinary player cannot speak at all");
        assertEquals(FORMATTED_WITHOUT_PREFIX, event.getFormat(),
                "the line did not carry the configured chat format: if Settings#getChatFormat stopped reading chat.format, or AbstractChatHandler#handleChatFormat resolved {PREFIX}/{DISPLAYNAME}/{MESSAGE} through different slots, the server renders the message with a format nobody configured");
        assertEquals("hello there", event.getMessage(),
                "the message body did not survive formatting: if FormatUtil#formatMessage started returning the formatted line instead of the coloured message, the format would embed itself and every line would print twice");
        final String line = this.rendered(speaker, event);
        assertTrue(line.contains("~Fancy"),
                "the line a recipient would read does not carry the sender's displayed name: if AbstractChatHandler#handleChatFormat stopped calling User#setDisplayNick before resolving {DISPLAYNAME}, or {DISPLAYNAME} stopped mapping to the display-name parameter, chat shows the raw account name and the nickname never appears");
        assertFalse(line.contains("chatSpeaker"),
                "the line carries the raw account name as well as the nickname: if {NICKNAME} were substituted into the display-name slot instead of the displayed name, a server that shows nicknames would print both names in every line");
        assertEquals(1, this.broadcasts.globals(),
                "one line produced " + this.broadcasts.globals() + " global chat events: if AbstractChatHandler#callChatEvent stopped being called exactly once per submitted line, listeners on GlobalChatEvent see a message once per duplicate");
        assertTrue(this.broadcasts.lastGlobal().getRecipients().contains(bystander),
                "the broadcast did not list the other online player as a recipient: if AbstractChatHandler#handleChatRecipients removed every recipient on a server with chat.radius at its default 0, only the sender would ever be in the audience");
    }

    @Test
    public void aMutedPlayersLinesAreRefusedAndReachNobody() {
        final PlayerMock speaker = this.player("mutedSpeaker");
        final PlayerMock witness = this.player("muteWitness");
        this.ess.getUser(speaker).setMuted(true);

        final AsyncPlayerChatEvent first = this.say(speaker, "can you hear me", witness);
        final AsyncPlayerChatEvent second = this.say(speaker, "can you hear me now", witness);

        assertTrue(first.isCancelled(),
                "a muted player's first line reached the server: if EssencePlayerListener#onPlayerChat stopped cancelling AsyncPlayerChatEvent when User#isMuted is true, a mute blocks nothing and everyone reads the silenced player");
        assertTrue(second.isCancelled(),
                "a muted player's second line was allowed: the gate reads User#isMuted on every event rather than once, so if it stopped being consulted on later events a muted player is silenced for one line only");
        assertEquals(0, this.broadcasts.globals() + this.broadcasts.locals(),
                "a muted player's line was broadcast: if the chat handler stopped honouring AbstractChatHandler#isAborted, the cancelled event is still delivered to the chat listeners and the line everyone should not see goes out");
        assertNull(witness.nextMessage(),
                "another player received something from a muted speaker's line: if EssencePlayerListener#onPlayerChat cancelled the event after the recipients were messaged, the bystander reads a line the mute exists to stop");
        assertTrue(this.messages(speaker).contains(this.expected("voiceSilenced")),
                "the muted player was not told they are silenced: if onPlayerChat stopped calling User#notifyMuted, their chat vanishes with no explanation and they retry into a wall");
    }

    @Test
    public void aTemporaryMuteHoldsItsWindowAndLiftsWhenTheStoredExpiryPasses() {
        final PlayerMock speaker = this.player("timedSpeaker");
        final PlayerMock witness = this.player("timedWitness");
        final User user = this.ess.getUser(speaker);
        user.setMuted(true);
        user.setMuteTimeout(System.currentTimeMillis() + 5 * MINUTE);

        final AsyncPlayerChatEvent insideWindow = this.say(speaker, "before the end", witness);

        assertTrue(insideWindow.isCancelled(),
                "a line inside a temporary mute reached the server: if EssencePlayerListener#onPlayerChat looked at User#getMuteTimeout and refused only after it passed, a timed mute would let the player talk until the clock runs out");

        user.setMuteTimeout(System.currentTimeMillis() - 1000L);
        assertTrue(user.checkMuteTimeout(System.currentTimeMillis()),
                "the stored expiry passed and the mute was not lifted: if User#checkMuteTimeout stopped clearing the muted flag when getMuteTimeout is in the past, the player stays silenced until a relog and the chat gate below never opens");

        final AsyncPlayerChatEvent afterWindow = this.say(speaker, "after the end", witness);

        assertFalse(afterWindow.isCancelled(),
                "a line after the mute's expiry was still refused: if the chat gate read the stored expiry instead of User#isMuted, or checkMuteTimeout cleared the deadline but not the flag, the sentence never ends");
        assertEquals(1, this.broadcasts.globals(),
                "the line after the expiry was not broadcast once: if the handler still held the aborted state of the earlier line in ChatProcessingCache, a line that passed the mute gate is dropped before it is delivered");
    }

    // ---------------------------------------------------------------- chat type

    @Test
    public void aShoutIsRefusedWithoutItsNodeOnAServerWithNoChatRadius() {
        this.setChatRadius(0);
        final PlayerMock speaker = this.player("plainShouter");
        final PlayerMock witness = this.player("shoutWitness");

        final AsyncPlayerChatEvent event = this.say(speaker, "!look over here", witness);

        assertTrue(event.isCancelled(),
                "a player without essence.chat.shout sent a shout on a server with chat.radius at 0: if"
                        + " AbstractChatHandler#handleChatRecipients returns at callChatEvent before the"
                        + " essence.chat.<type> check, the node the server grants to sell shout is only read on a"
                        + " server that also enabled a radius, and every other server hands the shout format to"
                        + " everyone");
        assertTrue(this.messages(speaker).contains(this.expected("notAllowedToShout")),
                "the ungranted shout was refused with nothing said about it: if the type gate only cancelled the"
                        + " event without User#sendTl, the player watches their line vanish and has no reason to"
                        + " read");
    }

    @Test
    public void aQuestionIsRefusedWithoutItsNodeOnAServerWithNoChatRadius() {
        this.setChatRadius(0);
        final PlayerMock speaker = this.player("plainAsker");
        final PlayerMock witness = this.player("questionWitness");

        final AsyncPlayerChatEvent event = this.say(speaker, "?how do I get home", witness);

        assertTrue(event.isCancelled(),
                "a player without essence.chat.question sent a question on a server with chat.radius at 0: if the"
                        + " essence.chat.<type> check stays below the radius early return, the node is unread on"
                        + " every server that never set a radius and the question format is free");
        assertTrue(this.messages(speaker).contains(this.expected("notAllowedToQuestion")),
                "the ungranted question was refused with nothing said about it: if the type gate only cancelled"
                        + " the event, the player is answered with silence rather than the message that names the"
                        + " node they need");
    }

    @Test
    public void aPlayerHoldingShoutStillSpeaksOnAServerWithNoChatRadius() {
        Essence.TESTING = false;
        this.setChatRadius(0);
        final PlayerMock speaker = this.player("grantedShouter", "essence.chat.shout");
        final PlayerMock witness = this.player("grantedWitness");

        final AsyncPlayerChatEvent event = this.say(speaker, "!look over here", witness);

        assertFalse(event.isCancelled(),
                "a player holding essence.chat.shout had their shout refused on a server with no radius: if the"
                        + " type gate that closes the free shout also refuses its holders, the node the server"
                        + " granted buys nothing and a paying player is silenced by the fix");
        assertTrue(this.broadcasts.lastGlobal().getRecipients().contains(witness),
                "the granted shout did not reach the other player: if the refusal branch cancelled before"
                        + " callChatEvent for holders as well, closing the ungranted shout takes shout chat away"
                        + " from everyone on a server with no radius");
    }

    @Test
    public void aPlayerDeniedReceiveShoutDoesNotReadAShoutOnAServerWithNoChatRadius() {
        Essence.TESTING = false;
        this.setChatRadius(0);
        final PlayerMock speaker = this.player("shoutingSpeaker", "essence.chat.shout");
        final PlayerMock denied = this.player("deafWitness");
        // The node is default: true, so a player with no attachment holds it; denying it takes an explicit false.
        denied.addAttachment(this.ess, "essence.chat.receive.shout", false);
        final PlayerMock allowed = this.player("hearingWitness", "essence.chat.receive.shout");

        final AsyncPlayerChatEvent event = this.say(speaker, "!over here", denied, allowed);

        assertFalse(event.isCancelled(),
                "the granted shout was refused, so this case cannot say what the denied witness read");
        assertFalse(event.getRecipients().contains(denied),
                "a player denied essence.chat.receive.shout was still a recipient of a shout on a server with"
                        + " chat.radius at 0: if the receive node is applied only by the radius branch's"
                        + " removeRecipients, the node a server sells to keep shout off a player's screen is unread"
                        + " on every server that never set a radius, and the shout reaches them anyway");
        assertTrue(event.getRecipients().contains(allowed),
                "the player holding essence.chat.receive.shout lost the shout too: if the receive filter ran with"
                        + " the node test inverted, closing the gap takes shout away from the players the server"
                        + " granted it to");
    }

    @Test
    public void aPlayerDeniedReceiveQuestionDoesNotReadAQuestionOnAServerWithNoChatRadius() {
        Essence.TESTING = false;
        this.setChatRadius(0);
        final PlayerMock speaker = this.player("askingSpeaker", "essence.chat.question");
        final PlayerMock denied = this.player("questionDeafWitness");
        // The node is default: true, so a player with no attachment holds it; denying it takes an explicit false.
        denied.addAttachment(this.ess, "essence.chat.receive.question", false);
        final PlayerMock allowed = this.player("questionHearingWitness", "essence.chat.receive.question");

        final AsyncPlayerChatEvent event = this.say(speaker, "?how far is spawn", denied, allowed);

        assertFalse(event.isCancelled(),
                "the granted question was refused, so this case cannot say what the denied witness read");
        assertFalse(event.getRecipients().contains(denied),
                "a player denied essence.chat.receive.question was still a recipient of a question on a server with"
                        + " chat.radius at 0: if the receive node lives below the radius early return, a server that"
                        + " never set a radius cannot keep questions off a player's screen");
        assertTrue(event.getRecipients().contains(allowed),
                "the player holding essence.chat.receive.question lost the question too: if the filter removed"
                        + " every recipient rather than only the ungranted ones, the question reaches nobody");
    }

    // ---------------------------------------------------------------- local radius

    @Test
    public void localChatReachesThePlayerInsideTheRadiusAndNotTheOneOutside() {
        Essence.TESTING = false;
        this.setChatRadius(100);
        final PlayerMock speaker = this.player("localSpeaker", "essence.chat.local");
        final PlayerMock near = this.player("localNear", "essence.chat.receive.local");
        final PlayerMock far = this.player("localFar", "essence.chat.receive.local");
        speaker.teleport(this.at(0.0));
        near.teleport(this.at(30.0));
        far.teleport(this.at(500.0));

        final AsyncPlayerChatEvent event = this.say(speaker, "anyone nearby", near, far);

        assertFalse(event.isCancelled(),
                "a player holding essence.chat.local had their local line refused: if AbstractChatHandler#handleChatRecipients inverted the essence.chat.local check, every local message is refused on a server with chat.radius set");
        assertTrue(event.getRecipients().contains(near),
                "the player inside the configured radius did not receive the local line: if handleChatRecipients compared Location#distanceSquared against the radius instead of its square, a radius of 100 would reach only players within ten blocks and this one at thirty would be dropped");
        assertFalse(event.getRecipients().contains(far),
                "the player outside the configured radius received the local line: if the delta test stopped aborting when delta > radiusSquared, or the radius were compared against a squared distance the wrong way round, local chat reaches the whole world");
        assertNull(far.nextMessage(),
                "the player outside the radius was sent something: if a removed recipient were still messaged by the spy or the local-prefix path, the radius would not keep a conversation local");
        assertEquals(1, this.broadcasts.locals(),
                "the local line did not raise exactly one local chat event: if handleChatRecipients stopped calling callChatEvent for the local type, plugins listening on LocalChatEvent never see local chat");
        assertEquals(0, this.broadcasts.globals(),
                "a line inside the radius was also broadcast globally: if the chat type resolved to UNKNOWN while a radius was configured, a message meant for thirty blocks goes to every world");
    }

    /**
     * A line whose only content is the colour codes the sender is allowed to use renders as nothing, and
     * {@code AbstractChatHandler#handleChatFormat} cancels it at {@code :77-80} without telling the sender. The
     * player types, watches their line disappear, and has no way to know their codes were dropped rather than the
     * message being refused for another reason.
     */
    @Test
    public void aLineThatIsOnlyColourCodesTellsTheSpeakerWhyItWasNotSent() {
        Essence.TESTING = false;
        final PlayerMock speaker = this.player("codesOnlySpeaker", "essence.chat.color");
        final PlayerMock witness = this.player("codesOnlyWitness");

        final AsyncPlayerChatEvent event = this.say(speaker, "&c&4", witness);

        assertTrue(event.isCancelled(),
                "a line that renders as nothing was broadcast: if handleChatFormat stopped cancelling when the "
                        + "formatted message is empty, every recipient reads a blank chat line");
        final String said = this.messages(speaker);
        assertTrue(said.contains("colour codes"),
                "the sender of a line that was nothing but colour codes was told "
                        + (said.isEmpty() ? "nothing" : said) + ": the line vanished from their screen and nothing "
                        + "says why, which reads the same as the server dropping their message");
    }

    /**
     * The same door on the shout path: with a radius configured, the shout prefix is stripped before the emptiness
     * check at {@code :111-115}, so a shout of nothing but colour codes is cancelled in silence too.
     */
    @Test
    public void aShoutThatIsOnlyColourCodesTellsTheSpeakerWhyItWasNotSent() {
        Essence.TESTING = false;
        this.setChatRadius(100);
        final PlayerMock speaker = this.player("codeShoutSpeaker", "essence.chat.color", "essence.chat.shout");
        final PlayerMock witness = this.player("codeShoutWitness");
        speaker.teleport(this.at(0.0));
        witness.teleport(this.at(10.0));

        final AsyncPlayerChatEvent event = this.say(speaker, "!&c", witness);

        assertTrue(event.isCancelled(),
                "a shout that renders as nothing was broadcast: if the emptiness check below the prefix strip "
                        + "stopped cancelling, every nearby player reads a blank shout");
        final String said = this.messages(speaker);
        assertTrue(said.contains("colour codes"),
                "the sender of a shout that was nothing but colour codes was told "
                        + (said.isEmpty() ? "nothing" : said) + ": the shout vanished and nothing explains it");
    }

    /**
     * A local line nobody is close enough to hear is answered with a sentence. {@code localNoOne} ships with an empty
     * value in {@code messages.properties}, {@code messages_en.properties} and {@code messages_en_GB.properties}, and
     * {@code User#sendTl} drops a translation that is blank, so the caller at
     * {@code AbstractChatHandler#handleChatRecipients} asks for a sentence and the speaker receives nothing at all.
     */
    @Test
    public void aLocalLineHeardByNobodyTellsTheSpeakerSo() {
        Essence.TESTING = false;
        this.setChatRadius(100);
        final PlayerMock speaker = this.player("lonelySpeaker", "essence.chat.local");
        speaker.teleport(this.at(0.0));

        final AsyncPlayerChatEvent event = this.say(speaker, "anyone out there");

        assertEquals(1, event.getRecipients().size(),
                "this case needs a local line heard by nobody but its speaker, and " + event.getRecipients().size()
                        + " players were in the audience");
        final String said = this.messages(speaker);
        assertTrue(said.contains("No one nearby can hear you"),
                "the speaker whose local line reached nobody was told " + (said.isEmpty() ? "nothing" : said)
                        + ": while localNoOne carries no value, User#sendTl drops the blank translation, so a line"
                        + " nobody in range received reads to its sender as delivered");
    }

    @Test
    public void aSpyOutsideTheRadiusSeesTheLineOnceAndIsNotAReceiver() {
        Essence.TESTING = false;
        this.setChatRadius(100);
        final PlayerMock speaker = this.player("spySpeaker", "essence.chat.local");
        final PlayerMock near = this.player("spyNear", "essence.chat.receive.local");
        final PlayerMock spy = this.player("spyFar", "essence.chat.receive.local", "essence.chat.spy");
        speaker.teleport(this.at(0.0));
        near.teleport(this.at(10.0));
        spy.teleport(this.at(400.0));

        final AsyncPlayerChatEvent event = this.say(speaker, "quiet word", near, spy);

        assertFalse(event.getRecipients().contains(spy),
                "a spy outside the radius stayed in the local audience: if handleChatRecipients added the aborted spy back to the recipients as well as to the spy list, the message is delivered to them twice — once by the server and once by the spy send");
        assertEquals(1, this.broadcasts.spies(),
                "the local line raised " + this.broadcasts.spies() + " spy events instead of one: if AbstractChatHandler#handleChatRecipients fired LocalChatSpyEvent per removed recipient or stopped firing it, a server with chat spies loses or duplicates the eavesdropped line");
        assertEquals(1, countOccurrences(this.messages(spy), "quiet word"),
                "the spy read the line once per delivery path rather than once in total: if a spy kept in the recipient set were also messaged by the spy loop, they read every local line twice");
    }

    /**
     * The exempt node {@code plugin.yml} publishes - "Allows the bearer to be exempt from the local chat spy permission"
     * - is asked on both socialspy paths before anything is echoed, and the local spy list is the one place that never
     * asked it: a speaker who holds it is still read by a spy standing outside the radius.
     */
    @Test
    public void aSpyExemptSpeakerIsNotEchoedToALocalSpy() {
        Essence.TESTING = false;
        this.setChatRadius(100);
        final PlayerMock speaker = this.player("exemptSpeaker", "essence.chat.local", "essence.chat.spy.exempt");
        final PlayerMock near = this.player("exemptNear", "essence.chat.receive.local");
        final PlayerMock spy = this.player("exemptSpy", "essence.chat.receive.local", "essence.chat.spy");
        speaker.teleport(this.at(0.0));
        near.teleport(this.at(10.0));
        spy.teleport(this.at(400.0));

        final AsyncPlayerChatEvent event = this.say(speaker, "private word", near, spy);

        assertTrue(event.getRecipients().contains(near),
                "the exempt node stopped the line reaching the player next to the speaker: if the exemption were asked"
                        + " of the recipients rather than of the speaker, a player who holds it could not be heard by"
                        + " anyone nearby");
        assertEquals(0, countOccurrences(this.messages(spy), "private word"),
                "a spy outside the radius read a line the speaker's essence.chat.spy.exempt node keeps out of a"
                        + " spy's ear everywhere else: if AbstractChatHandler#handleChatRecipients added the aborted"
                        + " spy without asking the node the socialspy paths ask, the exemption does nothing for local"
                        + " chat and a player who bought it is still overheard");
    }

    /**
     * The counter a server reports has to be fed by the stage both chat listeners share. The Spigot listener counts a
     * delivered line in {@code ChatHighest}, which no Paper server ever runs, and {@code AbstractChatHandler} - the
     * code the Paper listener's hooks call - counts nothing at all.
     *
     * <p>The case drives the shared submit stage through a bare subclass, which is the stage every listener goes
     * through, and then fires a line through the plugin manager as the control that the Spigot path counts it once
     * rather than twice.</p>
     */
    @Test
    public void theSharedChatStageCountsEachDeliveredLineOnce() {
        final PlayerMock speaker = this.player("countedSpeaker");
        final PlayerMock witness = this.player("countedWitness");
        final SubmitOnly submit = new SubmitOnly(this.ess);

        final long before = this.chatMessages();
        final AsyncPlayerChatEvent delivered = submit.line(speaker, "hello on paper", witness);

        assertFalse(delivered.isCancelled(), "the line the case counts was refused by the chat path itself");
        assertEquals(before + 1L, this.chatMessages(),
                "a line the shared chat submit stage handled was not counted: if the increment lives only in"
                        + " ChatHandler#ChatHighest, every Paper server - whose listener is a different class over the"
                        + " same shared stage - reports zero chat activity while Spigot servers report it");

        final AsyncPlayerChatEvent spigot = this.say(speaker, "hello on spigot", witness);
        assertFalse(spigot.isCancelled(), "the control line was refused by the chat path itself");
        assertEquals(before + 2L, this.chatMessages(),
                "one line delivered through the Spigot listener moved the counter by more than one: if the shared"
                        + " stage counted a line that ChatHandler#ChatHighest still counts too, the same message is"
                        + " reported twice");
    }

    // ---------------------------------------------------------------- prefixes

    @Test
    public void aPrefixFromPermissionsAppearsForItsHolderAndNotForAPlayerWithoutOne() {
        final PlayerMock vip = this.player("prefixedSpeaker");
        final PlayerMock plain = this.player("plainSpeaker");
        this.prefixes.prefix("prefixedSpeaker", "&a[VIP] ");

        final AsyncPlayerChatEvent vipEvent = this.say(vip, "hello");
        final AsyncPlayerChatEvent plainEvent = this.say(plain, "hello");

        assertEquals("§r§b[Chat] §a[VIP] %1$s§f: %2$s", vipEvent.getFormat(),
                "the prefix the player's permissions supply did not reach the format: if AbstractChatHandler#handleChatFormat stopped asking PermissionsHandler#getPrefix for the sender, or stopped resolving the {PREFIX} slot, a VIP's tag never appears in front of their name");
        assertEquals(FORMATTED_WITHOUT_PREFIX, plainEvent.getFormat(),
                "a player with no prefix had one anyway: if the prefix slot fell back to another player's or to a constant, every player reads as staff");
        assertTrue(this.rendered(vip, vipEvent).contains("§a[VIP] "),
                "the prefix was not colour-translated into the rendered line: if the prefix stopped going through FormatUtil#replaceFormat, a &-coded prefix reaches chat with its raw ampersands");
    }

    // ---------------------------------------------------------------- one delivery

    @Test
    public void oneLineIsBroadcastOnceWithAFormatterAndAListenerBothRegistered() {
        final PlayerMock speaker = this.player("onceSpeaker");
        final PlayerMock witness = this.player("onceWitness");
        this.annotator = new MessageAnnotator();
        this.server.getPluginManager().registerEvents(this.annotator, this.ess);

        final AsyncPlayerChatEvent event = this.say(speaker, "hello there", witness);

        assertEquals(1, this.broadcasts.globals(),
                "one line raised " + this.broadcasts.globals() + " global chat events with a second chat listener registered: if a listener were wired into both the formatting and the delivery stage, every plugin listening on GlobalChatEvent acts on the same message more than once");
        final String line = this.rendered(speaker, event);
        assertEquals(1, countOccurrences(line, "hello there"),
                "the message text appears " + countOccurrences(line, "hello there") + " times in one delivered line: if AbstractChatHandler#handleChatFormat ran twice over the same event — once per registered formatter — the second pass wraps the already-formatted line and the text is printed twice");
        assertEquals(1, countOccurrences(line, "[seen]"),
                "a listener's edit was applied " + countOccurrences(line, "[seen]") + " times to one line: if the recipients stage ran the message through the formatter again, every plugin edit is duplicated in what players read");
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Adds an online player in the test world, grants the exact nodes the case needs and returns it.
     *
     * @param name the player name, unique across the class
     * @param permissions permission nodes to grant before the player is used
     * @return the mock player
     */
    private PlayerMock player(final String name, final String... permissions) {
        final PlayerMock player = this.server.addPlayer(name);
        player.teleport(this.at(0.0));
        for (final String permission : permissions) {
            player.addAttachment(this.ess, permission, true);
        }
        final User user = this.ess.getUser(player);
        this.created.add(player);
        this.createdUsers.add(user);
        return player;
    }

    /**
     * A handler over nothing but the shared stage: it adds no hooks of its own, which is what makes it the stage
     * every chat listener - Spigot's and Paper's - goes through.
     */
    private static final class SubmitOnly extends AbstractChatHandler {

        private SubmitOnly(final Essence ess) {
            super(ess);
        }

        /**
         * Runs one line through the shared format and submit stages and returns the event as they left it.
         *
         * @param speaker the player speaking
         * @param message the line typed
         * @param recipients the other players in the audience
         * @return the event after the shared stages
         */
        private AsyncPlayerChatEvent line(final PlayerMock speaker, final String message,
                                          final PlayerMock... recipients) {
            final Set<Player> audience = new HashSet<>();
            audience.add(speaker);
            audience.addAll(Arrays.asList(recipients));
            final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, message, audience);
            final SpigotChatEvent wrapper = new SpigotChatEvent(event);
            this.handleChatFormat(wrapper);
            this.handleChatSubmit(wrapper);
            return event;
        }
    }

    /** The chat messages the server has counted so far. */
    private long chatMessages() {
        return this.ess.getMetrics().getRegistry().counter(MetricsCatalog.KEY_CHAT_MESSAGES);
    }

    /**
     * Fires one chat line through the plugin manager, which is what dispatches it to the listeners
     * {@code ChatHandler} registered, and reports the event after every listener has run.
     *
     * @param speaker the player speaking
     * @param message the line typed
     * @param recipients the other players in the audience
     * @return the event as the last listener left it
     */
    private AsyncPlayerChatEvent say(final PlayerMock speaker, final String message, final PlayerMock... recipients) {
        final Set<Player> audience = new HashSet<>();
        audience.add(speaker);
        audience.addAll(Arrays.asList(recipients));
        final AsyncPlayerChatEvent event = new AsyncPlayerChatEvent(false, speaker, message, audience);
        this.server.getPluginManager().callEvent(event);
        return event;
    }

    /**
     * Composes the line a recipient would read, the way the server renders chat: the format with the
     * sender's display name and the event's message substituted into its two parameters.
     *
     * @param speaker the player speaking
     * @param event the event after processing
     * @return the rendered line
     */
    private String rendered(final PlayerMock speaker, final AsyncPlayerChatEvent event) {
        return String.format(event.getFormat(), speaker.getDisplayName(), event.getMessage());
    }

    /** The wording a player reads for a translation key. */
    private String expected(final String key) {
        return this.ess.getAdventureFacet().miniToLegacy(I18n.tlLiteral(key));
    }

    private String messages(final PlayerMock player) {
        final StringBuilder builder = new StringBuilder();
        String message = player.nextMessage();
        while (message != null) {
            builder.append(message).append('\n');
            message = player.nextMessage();
        }
        return builder.toString();
    }

    private static int countOccurrences(final String haystack, final String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private Location at(final double x) {
        return new Location(this.world, x, 64.0, 0.0);
    }

    /**
     * Writes the chat format into the configuration {@link Settings#getChatFormat} reads and clears the
     * per-group cache it fills on first use, so the next line is formatted with this value.
     *
     * @param format the format as it appears in config.yml, with {@code &} colour codes
     */
    private void writeChatFormat(final String format) {
        try {
            final Settings settings = (Settings) this.ess.getSettings();
            final Field configField = Settings.class.getDeclaredField("config");
            configField.setAccessible(true);
            final EssenceConfiguration config = (EssenceConfiguration) configField.get(settings);
            config.setProperty("chat.format", format);

            final Field formatsField = Settings.class.getDeclaredField("chatFormats");
            formatsField.setAccessible(true);
            final Object formats = formatsField.get(settings);
            final Method clear = formats.getClass().getDeclaredMethod("clear");
            clear.setAccessible(true);
            clear.invoke(formats);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer keeps its chat format source in a config field and its cache in a chatFormats field, so the chat format cannot be configured for this test", ex);
        }
    }

    /**
     * Sets the radius {@link Settings#getChatRadius} answers with. The setting is read once per reload
     * into a field, so writing the field is what a reload with {@code chat.radius} changed would leave.
     *
     * @param radius the block radius, 0 for global chat
     */
    private void setChatRadius(final int radius) {
        try {
            final Field field = Settings.class.getDeclaredField("chatRadius");
            field.setAccessible(true);
            field.setInt(this.ess.getSettings(), radius);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("Settings no longer caches chat.radius in a chatRadius field, so local chat cannot be enabled for this test", ex);
        }
    }

    /**
     * Puts a permissions handler that supplies prefixes in front of the one the server resolved, so the
     * prefix slot can be exercised the way a permissions plugin fills it on a live server.
     */
    private void installPrefixes() {
        this.prefixes = new TestPrefixes();
        try {
            final Field field = PermissionsHandler.class.getDeclaredField("handler");
            field.setAccessible(true);
            field.set(this.ess.getPermissionsHandler(), this.prefixes);
        } catch (final ReflectiveOperationException ex) {
            throw new AssertionError("PermissionsHandler no longer keeps its delegate in a handler field, so a permissions prefix cannot be supplied to the chat formatter", ex);
        }
    }

    /**
     * A superperms handler that adds the one thing superperms cannot carry: a prefix per player. Every
     * other check is left to {@link SuperpermsHandler}, so granted nodes still answer the way the
     * production handler answers them.
     */
    private static final class TestPrefixes extends SuperpermsHandler {
        private final Map<String, String> prefixes = new HashMap<>();

        void prefix(final String playerName, final String prefix) {
            this.prefixes.put(playerName, prefix);
        }

        void clear() {
            this.prefixes.clear();
        }

        @Override
        public String getPrefix(final Player base) {
            return this.prefixes.get(base.getName());
        }
    }

    /** Counts the chat events the pipeline fires, so a delivery that happens twice is visible. */
    private static final class BroadcastRecorder implements Listener {
        private final List<GlobalChatEvent> global = new ArrayList<>();
        private final List<LocalChatEvent> local = new ArrayList<>();
        private final List<LocalChatSpyEvent> spy = new ArrayList<>();

        @EventHandler
        public void onGlobalChat(final GlobalChatEvent event) {
            this.global.add(event);
        }

        @EventHandler
        public void onLocalChat(final LocalChatEvent event) {
            this.local.add(event);
        }

        @EventHandler
        public void onLocalChatSpy(final LocalChatSpyEvent event) {
            this.spy.add(event);
        }

        int globals() {
            return this.global.size();
        }

        int locals() {
            return this.local.size();
        }

        int spies() {
            return this.spy.size();
        }

        GlobalChatEvent lastGlobal() {
            return this.global.get(this.global.size() - 1);
        }

        void clear() {
            this.global.clear();
            this.local.clear();
            this.spy.clear();
        }
    }

    /**
     * Stands in for the ordinary case of another plugin on the chat event: it listens to the same line
     * and edits the message after Essence has formatted it.
     */
    private static final class MessageAnnotator implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onChat(final AsyncPlayerChatEvent event) {
            event.setMessage(event.getMessage() + " [seen]");
        }
    }
}
