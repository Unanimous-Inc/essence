package dev.essence.core.trade;

import dev.essence.core.Essence;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TradeManagerTest {
    private Essence ess;
    private ServerMock server;
    private PlayerMock steve;
    private PlayerMock alex;
    private TradeManager trades;

    @BeforeEach
    public void setUp() throws TranslatableException {
        server = MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
        steve = server.addPlayer("Steve");
        alex = server.addPlayer("Alex");
        trades = ess.getTrades();
    }

    @AfterEach
    public void tearDown() throws TranslatableException {
        MockBukkit.unmock();
    }

    private TradeSession openSession() throws TranslatableException {
        trades.request(steve, alex);
        trades.accept(alex, null);
        return trades.sessionOf(steve);
    }

    @Test
    public void aRequestWaitsForTheTarget() throws TranslatableException {
        trades.request(steve, alex);

        assertTrue(trades.hasOutgoingRequest(steve.getUniqueId()));
        assertTrue(trades.hasIncomingRequest(alex.getUniqueId()));
        assertNull(trades.sessionOf(steve));
    }

    @Test
    public void youCannotRequestYourself() throws TranslatableException {
        assertThrows(TranslatableException.class, () -> trades.request(steve, steve));
    }

    @Test
    public void aSecondRequestToTheSamePlayerIsRefused() throws TranslatableException {
        trades.request(steve, alex);

        assertThrows(TranslatableException.class, () -> trades.request(steve, alex));
    }

    @Test
    public void aNewRequestReplacesTheOneThatWasNeverAnswered() throws TranslatableException {
        final PlayerMock third = server.addPlayer("Third");
        trades.request(steve, alex);

        trades.request(steve, third);

        assertFalse(trades.hasIncomingRequest(alex.getUniqueId()));
        assertTrue(trades.hasIncomingRequest(third.getUniqueId()));
    }

    @Test
    public void acceptingOpensOneWindowForBothPlayers() throws TranslatableException {
        final TradeSession session = openSession();

        assertNotNull(session);
        assertSame(session, trades.sessionOf(alex));
        assertTrue(trades.isTrading(steve.getUniqueId()));
        assertFalse(trades.hasIncomingRequest(alex.getUniqueId()));
    }

    @Test
    public void denyingClearsTheRequest() throws TranslatableException {
        trades.request(steve, alex);

        trades.deny(alex, null);

        assertFalse(trades.hasOutgoingRequest(steve.getUniqueId()));
        assertFalse(trades.hasIncomingRequest(alex.getUniqueId()));
    }

    @Test
    public void cancellingWithdrawsTheRequest() throws TranslatableException {
        trades.request(steve, alex);

        trades.cancel(steve);

        assertFalse(trades.hasIncomingRequest(alex.getUniqueId()));
        assertFalse(trades.hasOutgoingRequest(steve.getUniqueId()));
    }

    @Test
    public void eachPlayerOnlyOwnsTheirOwnRows() throws TranslatableException {
        final TradeSession session = openSession();

        assertTrue(session.ownsSlot(steve, TradeSession.FIRST_OFFER_START));
        assertFalse(session.ownsSlot(steve, TradeSession.SECOND_OFFER_START));
        assertTrue(session.ownsSlot(alex, TradeSession.SECOND_OFFER_START));
        assertFalse(session.ownsSlot(alex, TradeSession.FIRST_OFFER_START));
    }

    @Test
    public void oneConfirmationIsNotEnough() throws TranslatableException {
        final TradeSession session = openSession();
        session.getInventory().setItem(TradeSession.FIRST_OFFER_START, new ItemStack(Material.DIAMOND, 3));

        trades.confirm(session, steve);

        assertFalse(session.isFinished());
        assertTrue(session.isConfirmed(steve));
        assertFalse(alex.getInventory().contains(Material.DIAMOND));
    }

    @Test
    public void bothConfirmationsSwapTheItems() throws TranslatableException {
        final TradeSession session = openSession();
        session.getInventory().setItem(TradeSession.FIRST_OFFER_START, new ItemStack(Material.DIAMOND, 3));
        session.getInventory().setItem(TradeSession.SECOND_OFFER_START, new ItemStack(Material.EMERALD, 2));

        trades.confirm(session, steve);
        trades.confirm(session, alex);

        assertTrue(session.isFinished());
        assertNull(trades.sessionOf(steve));
        assertNull(trades.sessionOf(alex));
        assertTrue(alex.getInventory().contains(Material.DIAMOND));
        assertTrue(steve.getInventory().contains(Material.EMERALD));
        assertNull(session.getInventory().getItem(TradeSession.FIRST_OFFER_START));
        assertNull(session.getInventory().getItem(TradeSession.SECOND_OFFER_START));
    }

    @Test
    public void changingAnOfferClearsBothConfirmations() throws TranslatableException {
        final TradeSession session = openSession();
        trades.confirm(session, steve);

        trades.touch(session);

        assertFalse(session.isConfirmed(steve));
    }

    @Test
    public void abortingReturnsEveryItemToItsOwner() throws TranslatableException {
        final TradeSession session = openSession();
        session.getInventory().setItem(TradeSession.FIRST_OFFER_START, new ItemStack(Material.DIAMOND, 1));
        session.getInventory().setItem(TradeSession.SECOND_OFFER_START, new ItemStack(Material.EMERALD, 1));

        trades.abort(session, steve);

        assertTrue(session.isFinished());
        assertNull(trades.sessionOf(alex));
        assertTrue(steve.getInventory().contains(Material.DIAMOND));
        assertFalse(alex.getInventory().contains(Material.DIAMOND));
        assertTrue(alex.getInventory().contains(Material.EMERALD));
        assertFalse(steve.getInventory().contains(Material.EMERALD));
    }

    @Test
    public void aFinishedSessionIgnoresFurtherClicks() throws TranslatableException {
        final TradeSession session = openSession();
        trades.abort(session, steve);

        trades.confirm(session, alex);
        trades.touch(session);

        assertTrue(session.isFinished());
        assertFalse(session.isConfirmed(alex));
    }
}
