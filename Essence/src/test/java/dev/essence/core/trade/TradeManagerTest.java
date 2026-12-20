package dev.essence.core.trade;

import dev.essence.core.Essence;
import dev.essence.core.TestTeardown;
import dev.essence.core.User;
import dev.essence.core.config.EssenceConfiguration;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the player-to-player trade flow: the request lifecycle, the two-sided confirmation state
 * machine, and the rule that items end up with exactly one owner whether a trade completes or is
 * cancelled. Clicks and drags are fired through the registered listener so the tests exercise the
 * same routing the server does.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class TradeManagerTest {

    private ServerMock server;
    private Essence ess;
    private TradeManager trades;
    private PlayerMock steve;
    private PlayerMock alex;

    private final List<PlayerMock> created = new ArrayList<>();
    private int serial;

    /**
     * One server and one plugin load for the class: enabling Essence registers hundreds of
     * permissions and several scheduled tasks, and doing that per test method exhausts the
     * test worker heap.
     */
    @BeforeAll
    public void loadServerAndPlugin() {
        this.server = MockBukkit.mock();
        Essence.TESTING = true;
        this.ess = MockBukkit.load(Essence.class);
        this.trades = this.ess.getTrades();
    }

    @AfterAll
    public void unloadServerAndPlugin() {
        TestTeardown.settleAsyncWork(this.server);
        MockBukkit.unmock();
        Essence.TESTING = false;
    }

    @BeforeEach
    public void newPair() {
        this.steve = this.player("Steve");
        this.alex = this.player("Alex");
    }

    @AfterEach
    public void endEveryTrade() {
        for (final PlayerMock player : this.created) {
            final TradeSession session = this.trades.sessionOf(player);
            if (session != null) {
                this.trades.abort(session, player);
            }
            this.trades.forget(player.getUniqueId());
        }
        this.created.clear();
        this.settlePendingWork();
    }

    /**
     * Waits for the work this test handed to a background thread, so no test ends with a save still running.
     * <p>
     * A disconnect fires {@code PlayerQuitEvent}, whose handler calls {@code User.dispose()}: that saves the player's
     * data on the scheduler's async pool, and the save serialises a live configuration node. MockBukkit disables the
     * plugin - shutting {@code EssenceConfiguration}'s write queue down under that save - before it waits for async
     * tasks, so a save still in flight runs against a disabled plugin and the class fails from
     * {@code MockBukkit.unmock()} instead of from an assertion.
     * <p>
     * Polls the pool's own counters instead of calling {@code waitAsyncTasksFinished()}: that method also ticks the
     * live plugin's pending synchronous tasks, and the spawn teleport this class's extra players queue re-queues
     * itself every tick, so it never returns.
     */
    private void settlePendingWork() {
        final long deadline = System.currentTimeMillis() + 10000L;
        int idleChecks = 0;
        while (System.currentTimeMillis() < deadline && idleChecks < 2) {
            if (this.server.getScheduler().getNumberOfQueuedAsyncTasks() == 0
                    && this.server.getScheduler().getActiveWorkers().isEmpty()) {
                idleChecks++;
            } else {
                idleChecks = 0;
            }
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        EssenceConfiguration.flushPendingWrites();
    }

    /** A player with a name of their own, tracked so every test starts from an empty trade manager. */
    private PlayerMock player(final String name) {
        this.serial++;
        final PlayerMock player = this.server.addPlayer(name + this.serial);
        this.created.add(player);
        return player;
    }

    private TradeSession openSession() throws TranslatableException {
        this.trades.request(this.steve, this.alex);
        this.trades.accept(this.alex, null);
        final TradeSession session = this.trades.sessionOf(this.steve);
        assertNotNull(session);
        return session;
    }

    private static int count(final ItemStack[] contents, final Material material) {
        int total = 0;
        for (final ItemStack item : contents) {
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private static int held(final PlayerMock player, final Material material) {
        return count(player.getInventory().getContents(), material);
    }

    /** Offered items only: the confirm buttons sit in the same window and are emeralds. */
    private static int offered(final TradeSession session, final Material material) {
        int total = 0;
        final int end = TradeSession.SECOND_OFFER_START + TradeSession.OFFER_SLOTS;
        for (int slot = TradeSession.FIRST_OFFER_START; slot < end; slot++) {
            final ItemStack item = session.getInventory().getItem(slot);
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }
        return total;
    }

    /**
     * Emulates the click that carries a stack out of a player's inventory and into their trade
     * rows: the item leaves the inventory before it appears in the window, exactly once.
     */
    private static void offer(final TradeSession session, final PlayerMock owner, final int playerSlot, final int windowSlot) {
        final ItemStack stack = owner.getInventory().getItem(playerSlot);
        assertNotNull(stack);
        owner.getInventory().setItem(playerSlot, null);
        session.getInventory().setItem(windowSlot, stack);
    }

    /** The 30s request timeout has no clock seam, so the waiting request is aged directly. */
    private void ageWaitingRequest(final UUID target) throws ReflectiveOperationException {
        final Field incoming = TradeManager.class.getDeclaredField("incoming");
        incoming.setAccessible(true);
        final Object request = ((Map<?, ?>) incoming.get(this.trades)).get(target);
        assertNotNull(request);
        final Field expiresAt = request.getClass().getDeclaredField("expiresAt");
        expiresAt.setAccessible(true);
        expiresAt.setLong(request, System.currentTimeMillis() - 60000L);
    }

    private InventoryClickEvent click(final PlayerMock player, final ClickType type, final InventoryAction action,
            final int slot) {
        final InventoryType.SlotType slotType = slot < TradeSession.SIZE
                ? InventoryType.SlotType.CONTAINER
                : InventoryType.SlotType.QUICKBAR;
        final InventoryClickEvent event = new InventoryClickEvent(player.getOpenInventory(), slotType, slot, type,
                action);
        this.server.getPluginManager().callEvent(event);
        return event;
    }

    private InventoryDragEvent drag(final PlayerMock player, final int slot) {
        final Map<Integer, ItemStack> newItems = new HashMap<>();
        newItems.put(slot, new ItemStack(Material.DIAMOND, 1));
        final InventoryDragEvent event = new InventoryDragEvent(player.getOpenInventory(),
                new ItemStack(Material.DIAMOND), new ItemStack(Material.AIR), false, newItems);
        this.server.getPluginManager().callEvent(event);
        return event;
    }

    @Test
    public void aRequestWaitsForTheTarget() throws TranslatableException {
        this.trades.request(this.steve, this.alex);

        assertTrue(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
        assertTrue(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertNull(this.trades.sessionOf(this.steve));
    }

    @Test
    public void youCannotRequestYourself() {
        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.request(this.steve, this.steve));

        assertEquals("tradeSelf", error.getTlKey());
        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
    }

    @Test
    public void aSecondRequestToTheSamePlayerIsRefused() throws TranslatableException {
        this.trades.request(this.steve, this.alex);

        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.request(this.steve, this.alex));

        assertEquals("tradeAlreadyPending", error.getTlKey());
        assertTrue(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
    }

    @Test
    public void aNewRequestReplacesTheOneThatWasNeverAnswered() throws TranslatableException {
        final PlayerMock third = this.player("Third");
        this.trades.request(this.steve, this.alex);

        this.trades.request(this.steve, third);

        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertTrue(this.trades.hasIncomingRequest(third.getUniqueId()));
        assertTrue(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
    }

    @Test
    public void anIgnoringPlayerIsNotDisturbedByARequest() {
        final User alexUser = this.ess.getUser(this.alex);
        alexUser.setIgnoredPlayer(this.ess.getUser(this.steve), true);
        try {
            final TranslatableException error = assertThrows(TranslatableException.class,
                    () -> this.trades.request(this.steve, this.alex));

            assertEquals("tradeIgnored", error.getTlKey());
            assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
            assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
        } finally {
            alexUser.setIgnoredPlayer(this.ess.getUser(this.steve), false);
        }
    }

    @Test
    public void somebodyAlreadyInATradeCannotBeAsked() throws TranslatableException {
        final PlayerMock third = this.player("Third");
        this.openSession();

        assertEquals("tradeBusy",
                assertThrows(TranslatableException.class, () -> this.trades.request(third, this.steve)).getTlKey());
        assertEquals("tradeBusy",
                assertThrows(TranslatableException.class, () -> this.trades.request(this.steve, third)).getTlKey());
    }

    @Test
    public void acceptingOpensOneWindowForBothPlayers() throws TranslatableException {
        final TradeSession session = this.openSession();

        assertNotNull(session);
        assertSame(session, this.trades.sessionOf(this.alex));
        assertTrue(this.trades.isTrading(this.steve.getUniqueId()));
        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
        assertSame(session.getInventory(), this.steve.getOpenInventory().getTopInventory());
        assertSame(session.getInventory(), this.alex.getOpenInventory().getTopInventory());
    }

    @Test
    public void acceptingWithoutARequestIsRefused() {
        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.accept(this.alex, null));

        assertEquals("tradeNoRequest", error.getTlKey());
        assertNull(this.trades.sessionOf(this.alex));
    }

    @Test
    public void acceptingFromTheWrongPlayerIsRefused() throws TranslatableException {
        this.trades.request(this.steve, this.alex);

        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.accept(this.alex, "Notch"));

        assertEquals("tradeNoRequestFrom", error.getTlKey());
        assertTrue(this.trades.hasIncomingRequest(this.alex.getUniqueId()));

        this.trades.accept(this.alex, this.steve.getName().toLowerCase(Locale.ENGLISH));

        assertNotNull(this.trades.sessionOf(this.steve));
    }

    @Test
    public void aRequestCanOnlyBeAcceptedOnce() throws TranslatableException {
        final TradeSession session = this.openSession();

        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.accept(this.alex, null));

        assertEquals("tradeNoRequest", error.getTlKey());
        assertSame(session, this.trades.sessionOf(this.alex));
    }

    @Test
    public void denyingClearsTheRequest() throws TranslatableException {
        this.trades.request(this.steve, this.alex);

        this.trades.deny(this.alex, null);

        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertNull(this.trades.sessionOf(this.alex));
    }

    @Test
    public void denyingWithoutARequestIsRefused() {
        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.deny(this.alex, null));

        assertEquals("tradeNoRequest", error.getTlKey());
    }

    @Test
    public void cancellingWithdrawsTheRequest() throws TranslatableException {
        this.trades.request(this.steve, this.alex);

        this.trades.cancel(this.steve);

        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
    }

    @Test
    public void cancellingWithoutARequestIsRefused() {
        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.cancel(this.steve));

        assertEquals("tradeNoRequest", error.getTlKey());
    }

    @Test
    public void anExpiredRequestCannotBeAccepted() throws Exception {
        this.trades.request(this.steve, this.alex);
        this.ageWaitingRequest(this.alex.getUniqueId());

        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.accept(this.alex, null));

        assertEquals("tradeRequestExpiredOther", error.getTlKey(),
            "the answering player reads that the request expired; the requester's own sentence is not theirs");
        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
        assertNull(this.trades.sessionOf(this.steve));
        assertNull(this.trades.sessionOf(this.alex));
    }

    /**
     * The other half of the expired-request door. {@code accept} refuses a lapsed request; the player it lapsed on
     * can still walk to {@code /trade deny} with the same stale entry, and the answer must be the same fact rather
     * than a refusal that never happened.
     */
    @Test
    public void anExpiredRequestCannotBeDenied() throws Exception {
        this.trades.request(this.steve, this.alex);
        this.ageWaitingRequest(this.alex.getUniqueId());
        drainMessages(this.steve);
        drainMessages(this.alex);

        try {
            this.trades.deny(this.alex, null);
        } catch (final TranslatableException refused) {
            assertEquals("tradeRequestExpiredOther", refused.getTlKey(),
                "the player answering a request that lapsed is told it lapsed, not that they declined it");
        }

        final StringBuilder told = new StringBuilder();
        for (final String message : remainingMessages(this.steve)) {
            told.append(message).append(' ');
        }
        final String heard = told.toString().trim();
        assertFalse(heard.contains("declined your trade request"),
            "the requester is told '" + heard + "', a refusal that never happened: the request lapsed at the "
                + "30-second mark and could no longer be accepted, and the same state answered through /trade "
                + "accept says it expired");
        assertTrue(heard.contains("Your trade request to"),
            "the requester keeps the sentence that is true for them, 'Your trade request to <target> expired', and "
                + "is not handed the answering player's: '" + heard + "'");
        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
    }

    @Test
    public void aLiveRequestCanStillBeDenied() throws TranslatableException {
        this.trades.request(this.steve, this.alex);
        drainMessages(this.steve);
        drainMessages(this.alex);

        this.trades.deny(this.alex, null);

        final StringBuilder heard = new StringBuilder();
        for (final String message : remainingMessages(this.steve)) {
            heard.append(message).append(' ');
        }
        assertTrue(heard.toString().contains("declined your trade request"),
            "a request still inside its window is a refusal when it is denied: '" + heard.toString().trim() + "'");

        final StringBuilder answered = new StringBuilder();
        for (final String message : remainingMessages(this.alex)) {
            answered.append(message).append(' ');
        }
        assertTrue(answered.toString().contains("You declined the trade request from"),
            "the player who denied reads the refusal they made: '" + answered.toString().trim() + "'");
    }

    /**
     * The mirror of the case above: the expired answer is the requester's sentence, and it was being handed to the
     * player who answered, who reads a request they never sent.
     */
    @Test
    public void thePlayerAnsweringALapsedRequestIsNotToldTheySentIt() throws Exception {
        this.trades.request(this.steve, this.alex);
        this.ageWaitingRequest(this.alex.getUniqueId());
        drainMessages(this.steve);
        drainMessages(this.alex);

        final TranslatableException error = assertThrows(TranslatableException.class,
                () -> this.trades.accept(this.alex, null));

        assertEquals("tradeRequestExpiredOther", error.getTlKey(),
            "the player answering reads 'Your trade request to " + this.steve.getName() + " expired', a request "
                + "they never sent: the request was " + this.steve.getName() + "'s, to them");
    }

    @Test
    public void aRequestWithoutAnAcceptNeverTouchesAnInventory() throws TranslatableException {
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));

        this.trades.request(this.steve, this.alex);

        assertNull(this.trades.sessionOf(this.steve));
        assertNull(this.trades.sessionOf(this.alex));
        assertFalse(this.trades.isTrading(this.alex.getUniqueId()));
        assertEquals(3, held(this.steve, Material.DIAMOND));
        assertEquals(0, held(this.alex, Material.DIAMOND));
    }

    @Test
    public void eachPlayerOnlyOwnsTheirOwnRows() throws TranslatableException {
        final TradeSession session = this.openSession();
        final int firstRowEnd = TradeSession.FIRST_OFFER_START + TradeSession.OFFER_SLOTS - 1;
        final int secondRowEnd = TradeSession.SECOND_OFFER_START + TradeSession.OFFER_SLOTS - 1;

        assertTrue(session.ownsSlot(this.steve, TradeSession.FIRST_OFFER_START));
        assertTrue(session.ownsSlot(this.steve, firstRowEnd));
        assertFalse(session.ownsSlot(this.steve, TradeSession.SECOND_OFFER_START));
        assertFalse(session.ownsSlot(this.steve, secondRowEnd));
        assertTrue(session.ownsSlot(this.alex, TradeSession.SECOND_OFFER_START));
        assertTrue(session.ownsSlot(this.alex, secondRowEnd));
        assertFalse(session.ownsSlot(this.alex, TradeSession.FIRST_OFFER_START));
        assertFalse(session.ownsSlot(this.steve, TradeSession.FIRST_CONFIRM_SLOT));
        assertFalse(session.ownsSlot(this.alex, TradeSession.CANCEL_SLOT));
        assertEquals(TradeSession.FIRST_CONFIRM_SLOT, session.confirmSlot(this.steve));
        assertEquals(TradeSession.SECOND_CONFIRM_SLOT, session.confirmSlot(this.alex));
        assertSame(this.alex, session.other(this.steve));
        assertSame(this.steve, session.other(this.alex));
    }

    @Test
    public void oneConfirmationIsNotEnough() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);

        this.trades.confirm(session, this.steve);

        assertFalse(session.isFinished());
        assertTrue(session.isConfirmed(this.steve));
        assertFalse(session.isConfirmed(this.alex));
        assertEquals(0, held(this.alex, Material.DIAMOND));
        assertEquals(3, offered(session, Material.DIAMOND));
    }

    @Test
    public void confirmingTwiceFromTheSameSideChangesNothing() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);

        this.trades.confirm(session, this.steve);
        this.trades.confirm(session, this.steve);

        assertFalse(session.isFinished());
        assertTrue(session.isConfirmed(this.steve));
        assertFalse(session.isConfirmed(this.alex));
        assertEquals(3, offered(session, Material.DIAMOND));
        assertEquals(0, held(this.alex, Material.DIAMOND));
    }

    @Test
    public void bothConfirmationsSwapTheItems() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);

        this.trades.confirm(session, this.steve);
        this.trades.confirm(session, this.alex);

        assertTrue(session.isFinished());
        assertNull(this.trades.sessionOf(this.steve));
        assertNull(this.trades.sessionOf(this.alex));
        assertTrue(this.alex.getInventory().contains(Material.DIAMOND));
        assertTrue(this.steve.getInventory().contains(Material.EMERALD));
        assertEquals(3, held(this.alex, Material.DIAMOND));
        assertEquals(2, held(this.steve, Material.EMERALD));
        assertEquals(0, held(this.steve, Material.DIAMOND));
        assertEquals(0, held(this.alex, Material.EMERALD));
        assertNull(session.getInventory().getItem(TradeSession.FIRST_OFFER_START));
        assertNull(session.getInventory().getItem(TradeSession.SECOND_OFFER_START));
        assertEquals(0, offered(session, Material.DIAMOND) + offered(session, Material.EMERALD));
    }

    @Test
    public void changingAnOfferClearsBothConfirmations() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.trades.confirm(session, this.steve);

        this.trades.touch(session);

        assertFalse(session.isConfirmed(this.steve));
        assertFalse(session.isConfirmed(this.alex));
        assertFalse(session.isFinished());
    }

    @Test
    public void aChangedOfferNeedsBothSidesToConfirmAgain() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        this.alex.getInventory().setItem(1, new ItemStack(Material.EMERALD, 5));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);
        this.trades.confirm(session, this.steve);

        offer(session, this.alex, 1, TradeSession.SECOND_OFFER_START + 1);
        this.trades.touch(session);

        assertFalse(session.isConfirmed(this.steve));
        this.trades.confirm(session, this.steve);
        assertFalse(session.isFinished());

        this.trades.confirm(session, this.alex);

        assertTrue(session.isFinished());
        assertEquals(7, held(this.steve, Material.EMERALD));
        assertEquals(3, held(this.alex, Material.DIAMOND));
        assertEquals(0, held(this.steve, Material.DIAMOND));
        assertEquals(0, held(this.alex, Material.EMERALD));
    }

    @Test
    public void aFinishedTradeCannotBeRepeated() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);
        this.trades.confirm(session, this.steve);
        this.trades.confirm(session, this.alex);

        this.trades.confirm(session, this.steve);
        this.trades.confirm(session, this.alex);
        this.trades.touch(session);
        this.trades.abort(session, this.steve);

        assertEquals(3, held(this.alex, Material.DIAMOND));
        assertEquals(2, held(this.steve, Material.EMERALD));
        assertEquals(0, held(this.steve, Material.DIAMOND));
        assertEquals(0, held(this.alex, Material.EMERALD));
        assertNull(this.trades.sessionOf(this.steve));
        assertNull(this.trades.sessionOf(this.alex));
    }

    @Test
    public void abortingReturnsEveryItemToItsOwner() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(5, new ItemStack(Material.GOLD_INGOT, 1));
        this.alex.getInventory().setItem(5, new ItemStack(Material.GOLD_INGOT, 4));
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);

        this.trades.abort(session, this.steve);

        assertTrue(session.isFinished());
        assertNull(this.trades.sessionOf(this.steve));
        assertNull(this.trades.sessionOf(this.alex));
        assertEquals(3, held(this.steve, Material.DIAMOND));
        assertEquals(2, held(this.alex, Material.EMERALD));
        assertEquals(0, held(this.alex, Material.DIAMOND));
        assertEquals(0, held(this.steve, Material.EMERALD));
        assertEquals(1, held(this.steve, Material.GOLD_INGOT));
        assertEquals(4, held(this.alex, Material.GOLD_INGOT));
        assertEquals(0, offered(session, Material.DIAMOND) + offered(session, Material.EMERALD));
    }

    @Test
    public void abortingAfterAConfirmationStillReturnsTheItems() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);
        this.trades.confirm(session, this.steve);

        this.trades.abort(session, this.alex);

        assertTrue(session.isFinished());
        assertEquals(3, held(this.steve, Material.DIAMOND));
        assertEquals(2, held(this.alex, Material.EMERALD));
        assertEquals(0, held(this.alex, Material.DIAMOND));
        assertEquals(0, held(this.steve, Material.EMERALD));
    }

    /**
     * A plugin disable returns every open trade's offers, and tells both sides it did.
     *
     * <p>A trade's items live in the shared window rather than in a player's inventory, and nothing in the shutdown
     * path ends a session: a plugin disable closes the windows after its listeners are unregistered, so the close that
     * follows returns nothing and both offers go with the session object. This is the seam that has to answer that.</p>
     *
     * <p>The call site is {@code Essence#onDisable}, which a case cannot drive: disabling the class's plugin ends it
     * for the rest of the run and MockBukkit cannot bring it back. The defect is in this method, and the call is one
     * line above {@code cleanupOpenInventories()}.</p>
     */
    @Test
    public void aPluginDisableReturnsEveryOfferToItsOwner() throws Exception {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);
        // The request and accept flow above queued its own lines; the shutdown's notice has to be the one left.
        drainMessages(this.steve);
        drainMessages(this.alex);

        this.trades.abortAll();

        assertNull(this.trades.sessionOf(this.steve),
            "the session outlived the shutdown, so the next trade between these two is refused as busy");
        assertNull(this.trades.sessionOf(this.alex),
            "the session outlived the shutdown for the second side as well");
        assertEquals(3, held(this.steve, Material.DIAMOND),
            "the shutdown kept the offer that was in the window: a plugin disable returns every item to its owner");
        assertEquals(2, held(this.alex, Material.EMERALD),
            "the shutdown kept the second side's offer that was in the window");
        assertEquals(0, offered(session, Material.DIAMOND) + offered(session, Material.EMERALD),
            "the window still holds both offers after the shutdown, and no session owns it any more");

        final List<String> toldSteve = remainingMessages(this.steve);
        final List<String> toldAlex = remainingMessages(this.alex);
        assertEquals(1, toldSteve.size(),
            "a player whose trade the shutdown ended is told once, rather than left looking at a vanished window: "
                + toldSteve);
        assertTrue(toldSteve.get(0).contains("Trade cancelled."),
            "the shutdown's notice is the trade-cancelled line: " + toldSteve);
        assertEquals(1, toldAlex.size(),
            "the second player is told the same thing once: " + toldAlex);
        assertTrue(toldAlex.get(0).contains("Trade cancelled."),
            "the second player is told the trade ended, not that the other side cancelled it, which would name a "
                + "decision neither player made: " + toldAlex);
    }

    private static void drainMessages(final PlayerMock player) {
        while (player.nextMessage() != null) {
            // discard what an earlier step queued, so a case reads only what its own step sent
        }
    }

    private static List<String> remainingMessages(final PlayerMock player) {
        final List<String> messages = new ArrayList<>();
        String next = player.nextMessage();
        while (next != null) {
            messages.add(next);
            next = player.nextMessage();
        }
        return messages;
    }

    @Test
    public void closingTheWindowCancelsTheTrade() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);

        this.alex.closeInventory();

        assertTrue(session.isFinished());
        assertNull(this.trades.sessionOf(this.steve));
        assertEquals(3, held(this.steve, Material.DIAMOND));
        assertEquals(2, held(this.alex, Material.EMERALD));
        assertEquals(0, offered(session, Material.DIAMOND) + offered(session, Material.EMERALD));
    }

    @Test
    public void loggingOutReturnsTheItemsAndForgetsTheTrade() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);

        this.alex.disconnect();

        assertTrue(session.isFinished());
        assertNull(this.trades.sessionOf(this.steve));
        assertFalse(this.trades.isTrading(this.alex.getUniqueId()));
        assertFalse(this.trades.isTrading(this.steve.getUniqueId()));
        assertEquals(3, held(this.steve, Material.DIAMOND));
        assertEquals(2, held(this.alex, Material.EMERALD));
        assertEquals(0, offered(session, Material.DIAMOND) + offered(session, Material.EMERALD));
    }

    /**
     * The sender points a second request at someone else. The first target still holds the invitation he was sent -
     * {@code /trade accept <player>} - and the command he was told to type answers that he has no request at all.
     */
    @Test
    public void aRequestRetargetedByItsSenderIsNotLeftStanding() throws TranslatableException {
        this.trades.request(this.steve, this.alex);
        drainMessages(this.steve);
        drainMessages(this.alex);

        this.trades.request(this.steve, this.player("Third"));

        final StringBuilder told = new StringBuilder();
        for (final String message : remainingMessages(this.alex)) {
            told.append(message).append(' ');
        }
        assertFalse(told.toString().trim().isEmpty(),
            "Alex is told nothing when the request is replaced, though he was invited to '/trade accept "
                + this.steve.getName() + "' and the answer he now gets is 'You have no pending trade request'");
        assertTrue(told.toString().contains("was withdrawn") && told.toString().contains(this.steve.getName()),
            "Alex is told that the request from " + this.steve.getName() + " was withdrawn, in words that say the "
                + "request went rather than that either player decided anything: '" + told.toString().trim() + "'");

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.trades.accept(this.alex, null));
        assertEquals("tradeNoRequest", refused.getTlKey());
    }

    /**
     * The other side of the same removal: a newer sender takes the target, and the request it displaced belongs to
     * someone who was told it was sent and is never told it is gone.
     */
    @Test
    public void aRequestTakenByANewerOneIsNotLeftStanding() throws TranslatableException {
        final PlayerMock third = this.player("Third");
        this.trades.request(third, this.alex);
        drainMessages(third);
        drainMessages(this.alex);

        this.trades.request(this.steve, this.alex);

        final StringBuilder told = new StringBuilder();
        for (final String message : remainingMessages(third)) {
            told.append(message).append(' ');
        }
        assertFalse(told.toString().trim().isEmpty(),
            "Third is told nothing when a newer request takes his place, though he was told the request was sent "
                + "and '/trade cancel' now answers that he has no pending trade request");

        final TranslatableException refused = assertThrows(TranslatableException.class,
                () -> this.trades.cancel(third));
        assertEquals("tradeNoRequest", refused.getTlKey());
    }

    /**
     * The sender logs out with the request unanswered: the invitation it left behind is still standing in the
     * target's chat, and nothing says it is not.
     */
    @Test
    public void aRequestItsSenderLeavesWithIsNotLeftStanding() throws TranslatableException {
        this.trades.request(this.steve, this.alex);
        drainMessages(this.alex);

        this.steve.disconnect();

        final StringBuilder told = new StringBuilder();
        for (final String message : remainingMessages(this.alex)) {
            told.append(message).append(' ');
        }
        assertFalse(told.toString().trim().isEmpty(),
            "Alex is told nothing when the sender leaves, though the invitation to '/trade accept "
                + this.steve.getName() + "' is gone and the answer is 'You have no pending trade request'");
        assertTrue(told.toString().contains("was withdrawn") && told.toString().contains(this.steve.getName()),
            "Alex is told the request from " + this.steve.getName() + " was withdrawn when the sender logged out, "
                + "in words that name no decision: '" + told.toString().trim() + "'");
    }

    /**
     * And the same on the other side: the target logs out, and the requester's own request is gone while he was told
     * it was sent.
     */
    @Test
    public void aRequestItsTargetLeavesWithIsNotLeftStanding() throws TranslatableException {
        this.trades.request(this.steve, this.alex);
        drainMessages(this.steve);

        this.alex.disconnect();

        final StringBuilder told = new StringBuilder();
        for (final String message : remainingMessages(this.steve)) {
            told.append(message).append(' ');
        }
        assertFalse(told.toString().trim().isEmpty(),
            "the requester is told nothing when the target leaves, though his request is gone and '/trade cancel' "
                + "answers that he has no pending trade request");
    }

    /**
     * A request that ran out is not a request that is still waiting: asking the same player again has to send a new
     * one, not answer that one is already pending.
     */
    @Test
    public void aLapsedRequestDoesNotBlockAskingAgain() throws Exception {
        this.trades.request(this.steve, this.alex);
        this.ageWaitingRequest(this.alex.getUniqueId());
        drainMessages(this.steve);
        drainMessages(this.alex);

        TranslatableException refused = null;
        try {
            this.trades.request(this.steve, this.alex);
        } catch (final TranslatableException refusal) {
            refused = refusal;
        }
        assertNull(refused,
            "the sender is refused with '" + (refused == null ? "" : refused.getTlKey()) + "' - 'You already sent a "
                + "trade request. Cancel it with /trade cancel first.' - for a request the target can no longer accept");

        final StringBuilder told = new StringBuilder();
        for (final String message : remainingMessages(this.steve)) {
            told.append(message).append(' ');
        }
        assertTrue(told.toString().contains("Trade request sent to"),
            "the sender is told the new request went out: '" + told.toString().trim() + "'");
        assertTrue(this.trades.hasIncomingRequest(this.alex.getUniqueId()),
            "no request is waiting on the target after the sender asked again");
    }

    /**
     * Cancelling a request that already lapsed is not a cancellation: the sender is told it expired, and the target is
     * not told about a decision nobody made.
     */
    @Test
    public void cancellingALapsedRequestIsNotReportedAsACancellation() throws Exception {
        this.trades.request(this.steve, this.alex);
        this.ageWaitingRequest(this.alex.getUniqueId());
        drainMessages(this.steve);
        drainMessages(this.alex);

        this.trades.cancel(this.steve);

        final StringBuilder told = new StringBuilder();
        for (final String message : remainingMessages(this.steve)) {
            told.append(message).append(' ');
        }
        assertTrue(told.toString().contains("expired"),
            "the sender is told the request expired rather than that a trade was cancelled: '"
                + told.toString().trim() + "'");

        final StringBuilder toldTarget = new StringBuilder();
        for (final String message : remainingMessages(this.alex)) {
            toldTarget.append(message).append(' ');
        }
        assertTrue(toldTarget.toString().trim().isEmpty(),
            "the target is told '" + toldTarget.toString().trim() + "' about a cancellation nobody made");
        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
    }

    @Test
    public void loggingOutWithdrawsAnUnansweredRequest() throws TranslatableException {
        this.trades.request(this.steve, this.alex);

        this.steve.disconnect();

        assertFalse(this.trades.hasIncomingRequest(this.alex.getUniqueId()));
        assertFalse(this.trades.hasOutgoingRequest(this.steve.getUniqueId()));
    }

    @Test
    public void clickingConfirmConfirmsForTheClickerOnly() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);

        this.click(this.steve, ClickType.LEFT, InventoryAction.PICKUP_ALL, TradeSession.FIRST_CONFIRM_SLOT);

        assertTrue(session.isConfirmed(this.steve));
        assertFalse(session.isConfirmed(this.alex));
        assertFalse(session.isFinished());
        assertEquals(Material.EMERALD_BLOCK,
                session.getInventory().getItem(TradeSession.FIRST_CONFIRM_SLOT).getType());
        assertEquals(Material.EMERALD, session.getInventory().getItem(TradeSession.SECOND_CONFIRM_SLOT).getType());

        this.click(this.alex, ClickType.LEFT, InventoryAction.PICKUP_ALL, TradeSession.SECOND_CONFIRM_SLOT);

        assertTrue(session.isFinished());
        assertEquals(3, held(this.alex, Material.DIAMOND));
        assertEquals(0, held(this.steve, Material.DIAMOND));
    }

    @Test
    public void clickingTheOtherSidesConfirmButtonDoesNothing() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.trades.confirm(session, this.alex);

        final InventoryClickEvent event =
                this.click(this.steve, ClickType.LEFT, InventoryAction.PICKUP_ALL, TradeSession.SECOND_CONFIRM_SLOT);

        assertTrue(event.isCancelled());
        assertFalse(session.isConfirmed(this.steve));
        assertTrue(session.isConfirmed(this.alex));
        assertFalse(session.isFinished());
    }

    @Test
    public void clickingCancelAbortsForBoth() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);

        final InventoryClickEvent event =
                this.click(this.alex, ClickType.LEFT, InventoryAction.PICKUP_ALL, TradeSession.CANCEL_SLOT);

        assertTrue(event.isCancelled());
        assertTrue(session.isFinished());
        assertNull(this.trades.sessionOf(this.steve));
        assertEquals(3, held(this.steve, Material.DIAMOND));
        assertEquals(2, held(this.alex, Material.EMERALD));
    }

    @Test
    public void clickingTheOtherSidesRowsIsCancelled() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.trades.confirm(session, this.steve);

        final InventoryClickEvent event =
                this.click(this.steve, ClickType.LEFT, InventoryAction.PICKUP_ALL, TradeSession.SECOND_OFFER_START);

        assertTrue(event.isCancelled());
        assertTrue(session.isConfirmed(this.steve));
        assertFalse(session.isFinished());
    }

    @Test
    public void clickingYourOwnRowsClearsConfirmations() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.trades.confirm(session, this.steve);

        final InventoryClickEvent event =
                this.click(this.steve, ClickType.LEFT, InventoryAction.PICKUP_ALL, TradeSession.FIRST_OFFER_START);

        assertFalse(event.isCancelled());
        assertFalse(session.isConfirmed(this.steve));
        assertFalse(session.isConfirmed(this.alex));
    }

    @Test
    public void shiftClickingFromYourOwnInventoryIsCancelled() throws TranslatableException {
        final TradeSession session = this.openSession();

        final InventoryClickEvent event = this.click(this.steve, ClickType.SHIFT_LEFT,
                InventoryAction.MOVE_TO_OTHER_INVENTORY, TradeSession.SIZE + 9);

        assertTrue(event.isCancelled());
        assertFalse(session.isFinished());
    }

    @Test
    public void draggingIntoTheOtherSidesRowsIsCancelled() throws TranslatableException {
        this.openSession();

        final InventoryDragEvent event = this.drag(this.steve, TradeSession.SECOND_OFFER_START);

        assertTrue(event.isCancelled());
    }

    @Test
    public void draggingIntoYourOwnRowsClearsConfirmations() throws TranslatableException {
        final TradeSession session = this.openSession();
        this.trades.confirm(session, this.steve);

        final InventoryDragEvent event = this.drag(this.steve, TradeSession.FIRST_OFFER_START);

        assertFalse(event.isCancelled());
        assertFalse(session.isConfirmed(this.steve));
    }

    /**
     * A click another plugin cancels ends the trade instead of confirming it, and both sides get their own offer back.
     *
     * <p>The canceller registers at {@code HIGH} after the plugin's own handler, so it is the ordering the trade
     * asserts that decides this: while the trade acts at {@code HIGH} it reaches the confirmation first and hands the
     * items over behind a refusal. Honouring the veto means the confirm never runs - the session ends, each offer is
     * back in the hands of the player who made it, and both players are told the trade is over, because a trade that
     * silently evaporates under another plugin's veto is the same lie as one that completes behind it.</p>
     */
    @Test
    public void aClickAnotherPluginCancelsEndsTheTradeAndReturnsBothOffers() throws Exception {
        final TradeSession session = this.openSession();
        this.steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
        this.alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
        offer(session, this.steve, 0, TradeSession.FIRST_OFFER_START);
        offer(session, this.alex, 0, TradeSession.SECOND_OFFER_START);
        // One side is already confirmed, so Alex's click is the one that would complete the trade.
        this.trades.confirm(session, this.steve);
        drainMessages(this.steve);
        drainMessages(this.alex);

        final RefusingClicks refusing = new RefusingClicks();
        this.server.getPluginManager().registerEvents(refusing, this.ess);
        try {
            final InventoryClickEvent event =
                    this.click(this.alex, ClickType.LEFT, InventoryAction.PICKUP_ALL, TradeSession.SECOND_CONFIRM_SLOT);

            assertEquals(3, held(this.steve, Material.DIAMOND),
                "another plugin refused the click on Alex's confirm button and the trade completed anyway: Steve's "
                    + "diamond went to Alex behind the refusal. Honouring the cancel means the confirm never runs, both "
                    + "offers are back with the players who made them, and both are told the trade is over");
            assertEquals(2, held(this.alex, Material.EMERALD),
                "Alex's emerald travelled behind the refused click, so the exchange happened under a veto");
            assertEquals(0, offered(session, Material.DIAMOND) + offered(session, Material.EMERALD),
                "both offers have to leave the window and go back to their owners: " + event.getResult());
            assertNull(this.trades.sessionOf(this.steve),
                "the trade outlived the click another plugin refused, so the next /trade between them is refused busy");
            assertNull(this.trades.sessionOf(this.alex),
                "the trade outlived the refused click for the second side as well");
            final List<String> toldSteve = remainingMessages(this.steve);
            final List<String> toldAlex = remainingMessages(this.alex);
            assertEquals(1, toldSteve.size(),
                "the trade ended under a veto and Steve was not told: a trade that evaporates silently under another "
                    + "plugin's cancel is the same lie as one that completes behind it: " + toldSteve);
            assertTrue(toldSteve.get(0).contains("Trade cancelled."),
                "Steve was told something other than the trade ended: " + toldSteve);
            assertEquals(1, toldAlex.size(),
                "Alex was not told the trade ended either, and his click is the one that was refused: " + toldAlex);
            assertTrue(toldAlex.get(0).contains("Trade cancelled."),
                "Alex is told the trade ended, not that the other side cancelled it, which would name a decision "
                    + "neither player made: " + toldAlex);
        } finally {
            HandlerList.unregisterAll(refusing);
        }
    }

    /** Another plugin that refuses every click, registered after the trade's own handler. */
    private static final class RefusingClicks implements Listener {
        @EventHandler(priority = EventPriority.HIGH)
        public void onClick(final InventoryClickEvent event) {
            event.setCancelled(true);
        }
    }
}
