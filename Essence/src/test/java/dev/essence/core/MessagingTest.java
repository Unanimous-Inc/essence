package dev.essence.core;

import dev.essence.core.commands.IEssenceCommand;
import dev.essence.core.commands.NoChargeException;
import dev.essence.core.utils.FormatUtil;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class MessagingTest {

    private PlayerMock base1;
    private Essence ess;
    private ServerMock server;

    @BeforeEach
    void setUp() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        base1 = server.addPlayer("testPlayer1");
        ess.getUser(base1);
    }

    @AfterEach
    void tearDown() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
    }

    private void runCommand(final String command, final User user, final String args) throws Exception {
        runCommand(command, user, args.split("\\s+"));
    }

    private void runCommand(final String command, final User user, final String[] args) throws Exception {
        final IEssenceCommand cmd;

        try {
            cmd = (IEssenceCommand) Essence.class.getClassLoader()
                .loadClass("dev.essence.core.commands.Command" + command).newInstance();
            cmd.setEssence(ess);
            cmd.run(server, user, command, null, args);
        } catch (final NoChargeException ignored) {
        }

    }

    private void runConsoleCommand(final String command, final String args) throws Exception {
        runConsoleCommand(command, args.split("\\s+"));
    }

    private void runConsoleCommand(final String command, final String[] args) throws Exception {
        final IEssenceCommand cmd;

        final CommandSender sender = server.getConsoleSender();

        try {
            cmd = (IEssenceCommand) Essence.class.getClassLoader()
                .loadClass("dev.essence.core.commands.Command" + command).newInstance();
            cmd.setEssence(ess);
            cmd.run(server, new CommandSource(ess, sender), command, null, args);
        } catch (final NoChargeException ignored) {
        }
    }

    /**
     * A private message refused because the recipient ignores the sender is dropped, and the sender used to be told
     * nothing at all: {@code SimpleMessageRecipient} answers every other refusal - disabled messages, an offline
     * recipient, a mute - and answered this one with a bare {@code break}.
     */
    @Test
    public void aMessageDroppedByAnIgnoreTellsTheSenderItWasNotDelivered() throws Exception {
        final User sender = ess.getUser(base1);
        final PlayerMock ignorer = server.addPlayer("ignoringPlayer");
        ess.getUser(ignorer).setIgnoredPlayer(sender, true);
        drain(base1);
        drain(ignorer);

        runCommand("msg", sender, "ignoringPlayer hello there");

        assertNull(ignorer.nextMessage(),
            "the message reached a player who ignores the sender, so this case cannot say what the sender was told");
        final String told = base1.nextMessage();
        assertNotNull(told,
            "the sender was told nothing at all: /msg dropped the line at the recipient's ignore and neither party "
                + "heard a word about it");
        assertTrue(told.contains("That player is ignoring you"),
            "the sender is told '" + told + "' where the message was dropped because the recipient ignores them");
    }

    /**
     * A whisper the recipient's ignore refused is invisible to SocialSpy, although a muted player's refused whisper is
     * deliberately shown to spies with a marker of its own: a moderator's view stops at exactly the refusals a victim
     * asked for, and a whisper that was never delivered is shown - to spies only - marked as the refusal it was.
     */
    @Test
    public void aWhisperDroppedByAnIgnoreIsShownToSocialSpyMarked() throws Exception {
        final User sender = ess.getUser(base1);
        final PlayerMock ignorer = server.addPlayer("ignoringPlayer");
        ess.getUser(ignorer).setIgnoredPlayer(sender, true);
        final PlayerMock spyPlayer = server.addPlayer("theSpy");
        ess.getUser(spyPlayer).setSocialSpyEnabled(true);
        final PlayerMock notASpy = server.addPlayer("notASpy");
        drain(base1);
        drain(ignorer);
        drain(spyPlayer);
        drain(notASpy);

        runCommand("msg", sender, "ignoringPlayer hello there");

        assertNull(ignorer.nextMessage(),
            "the whisper reached a player who ignores the sender, so this case cannot say what the spy was shown");
        final String told = base1.nextMessage();
        assertNotNull(told, "the sender was told nothing about a whisper the ignore dropped");
        assertTrue(told.contains("That player is ignoring you"),
            "the sender is told '" + told + "' where the whisper was dropped by an ignore");
        final String spyHeard = spyPlayer.nextMessage();
        assertNotNull(spyHeard,
            "the spy was shown nothing of a whisper the ignore refused: a victim's own ignore hides the harassment "
                + "the spy is watching for");
        assertTrue(spyHeard.contains("(ignored)"),
            "the spy is shown '" + spyHeard + "' with no marker that the whisper reached nobody, so a refused whisper "
                + "reads exactly like a delivered one");
        assertNull(notASpy.nextMessage(),
            "a player without SocialSpy was shown a private message they never received");
    }

    /**
     * A reply the recipient's /msgtoggle refuses is billed to the sender anyway: the command gate charges after
     * {@code Commandr} returns and the command discards the {@code MessageResponse} it is handed, so a reply that
     * reached nobody costs the sender the command's price while the sender is told it was dropped.
     */
    @Test
    public void aReplyDroppedByMsgtoggleIsNotCharged() throws Exception {
        final User sender = ess.getUser(base1);
        final PlayerMock friend = server.addPlayer("replyFriend");
        final User friendUser = ess.getUser(friend);
        friendUser.sendMessage(sender, "first");
        assertEquals(friendUser, sender.getReplyRecipient(),
            "the fixture's first message did not make the friend the reply target, so /r has nowhere to go");
        friendUser.setIgnoreMsg(true);
        setCommandCost("r", BigDecimal.TEN);
        sender.setMoney(BigDecimal.valueOf(100.0D));
        drain(base1);
        drain(friend);

        runCommand("r", sender, "hello there");

        assertNull(friend.nextMessage(),
            "the reply reached a player who has messages disabled, so this case cannot say what it cost");
        final String told = base1.nextMessage();
        assertNotNull(told, "the sender was told nothing about a reply the recipient's /msgtoggle dropped");
        assertTrue(told.contains("has messages disabled"),
            "the sender is told '" + told + "' where the reply was dropped by the recipient's /msgtoggle");
        assertEquals(0, BigDecimal.valueOf(100.0D).compareTo(sender.getMoney()),
            "the sender paid " + BigDecimal.valueOf(100.0D).subtract(sender.getMoney()) + " for a reply nobody"
                + " received: the balance is " + sender.getMoney() + " after the recipient's /msgtoggle dropped it,"
                + " and the sender was told the reply was not delivered");
    }

    /**
     * Prices one command the way {@code command-costs} does at startup, and proves the gate reads that price - the
     * shipped config leaves the section empty, so the cache is null until a server prices something.
     */
    @SuppressWarnings("unchecked")
    private void setCommandCost(final String command, final BigDecimal cost) throws Exception {
        final Field field = Settings.class.getDeclaredField("commandCosts");
        field.setAccessible(true);
        Map<String, BigDecimal> costs = (Map<String, BigDecimal>) field.get(ess.getSettings());
        if (costs == null) {
            costs = new HashMap<>();
            field.set(ess.getSettings(), costs);
        }
        costs.put(command, cost);
        assertEquals(0, cost.compareTo(ess.getSettings().getCommandCost(command)),
            "the gate reads " + ess.getSettings().getCommandCost(command) + " for " + command
                + ", so this case cannot say what a dropped reply cost");
    }

    /** Empties what the fixture queued, so the case reads only what its own call sent. */
    private static void drain(final PlayerMock player) {
        while (player.nextMessage() != null) {
            continue;
        }
    }

    /**
     * A whisper the console receives is a private message like any other, and no SocialSpy has ever seen one:
     * {@code SimpleMessageRecipient#sendSocialSpy} bails out on a recipient that resolves to no user, which is how the
     * console is represented, so a spy's view of a conversation stops at the party it cannot resolve.
     */
    @Test
    public void aWhisperToTheConsoleIsSeenByASocialSpy() throws Exception {
        final User sender = ess.getUser(base1);
        final PlayerMock spyPlayer = server.addPlayer("theSpy");
        ess.getUser(spyPlayer).setSocialSpyEnabled(true);
        final MessageTarget console = (MessageTarget) server.getConsoleSender();
        drain(base1);
        drain(spyPlayer);
        drainSaid(console);

        runCommand("msg", sender, "Console hello there");

        final String consoleHeard = drainSaid(console);
        assertTrue(consoleHeard.contains("hello there"),
            "the console never received the whisper, so this case cannot say what the spy was shown");
        final String spyHeard = drainSaid(spyPlayer);
        assertEquals("[SS] [testPlayer1 -> Console] hello there", FormatUtil.stripFormat(spyHeard).trim(),
            "the spy is shown '" + spyHeard + "' where a whisper to the console should read as the delivered line it "
                + "was: the socialspy line stops at a recipient that holds no user, so a conversation with the "
                + "console is invisible to every spy");
    }

    /** Everything the target has been told since the last read, as one string. */
    private static String drainSaid(final MessageTarget target) {
        final StringBuilder said = new StringBuilder();
        String next = target.nextMessage();
        while (next != null) {
            said.append(next).append('\n');
            next = target.nextMessage();
        }
        return said.toString();
    }

    @Test
    public void testNullLastMessageReplyRecipient() {
        assertThrows(Exception.class, () -> {
            final User user1 = ess.getUser(base1);
            final Console console = Console.getInstance();
            if (ess.getSettings().isLastMessageReplyRecipient()) {
                assertNull(console.getReplyRecipient()); // console never messaged or received messages from anyone.

                if (ess.getSettings().isLastMessageReplyRecipient()) {
                    runCommand("r", user1, "This is me sending you a message using /r without you replying!");
                }

                // Not really much of a strict test, but just "testing" console output.
                user1.setAfk(true);

                // Console replies using "/r Hey, son!"
                //
                // This throws Exception because the console hasnt messaged anyone.
                runConsoleCommand("r", "Hey, son!");
            } else {
                throw new Exception(); // Needed to prevent build failures.
            }
        });
    }

    @Test
    public void testNonNullLastMessageReplyRecipient() throws Exception {
        final User user1 = ess.getUser(base1);
        final Console console = Console.getInstance();

        if (ess.getSettings().isLastMessageReplyRecipient()) {
            assertNull(console.getReplyRecipient()); // console never messaged or received messages from anyone.

            // user1 messages console saying "Hey, master!"
            runCommand("msg", user1, console.getName() + " Hey, master!");

            // console should now have its reply-recipient as user1, since the console doesn't have a previous recipient.
            assertEquals(user1, console.getReplyRecipient());

            if (ess.getSettings().isLastMessageReplyRecipient()) {
                runCommand("r", user1, "This is me sending you a message using /r without you replying!");
            }

            // Not really much of a strict test, but just "testing" console output. 
            user1.setAfk(true);

            runConsoleCommand("r", "Hey, son!");
        }
    }
}
