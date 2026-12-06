package dev.essence.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class BountiesTest {
    private Essence ess;

    @BeforeEach
    public void setUp() {
        MockBukkit.mock();
        Essence.TESTING = true;
        ess = MockBukkit.load(Essence.class);
    }

    @AfterEach
    public void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    public void poolsAccumulatePerPlayer() {
        final Bounties bounties = ess.getBounties();
        assertEquals(0, bounties.get("Steve").compareTo(BigDecimal.ZERO));

        assertEquals(0, bounties.add("Steve", new BigDecimal("10")).compareTo(new BigDecimal("10")));
        assertEquals(0, bounties.add("Steve", new BigDecimal("5")).compareTo(new BigDecimal("15")));
        assertEquals(0, bounties.get("steve").compareTo(new BigDecimal("15")));
        assertEquals(0, bounties.get("Alex").compareTo(BigDecimal.ZERO));
    }

    @Test
    public void claimingHandsOverThePoolAndClearsIt() {
        final Bounties bounties = ess.getBounties();
        bounties.add("Steve", new BigDecimal("25"));

        assertEquals(0, bounties.claim("Steve").compareTo(new BigDecimal("25")));
        assertNull(bounties.claim("Steve"), "a claimed pool must not be claimable twice");
        assertEquals(0, bounties.get("Steve").compareTo(BigDecimal.ZERO));
    }

    @Test
    public void poolsSurviveAReload() {
        ess.getBounties().add("Steve", new BigDecimal("40"));

        ess.getBounties().reloadConfig();

        assertEquals(0, ess.getBounties().get("Steve").compareTo(new BigDecimal("40")));
    }

    @Test
    public void topListsTheRichestFirst() {
        final Bounties bounties = ess.getBounties();
        bounties.add("Steve", new BigDecimal("10"));
        bounties.add("Alex", new BigDecimal("30"));

        final List<Bounties.Entry> top = bounties.top();

        assertEquals(2, top.size());
        assertEquals("Alex", top.get(0).getTarget());
        assertEquals("Steve", top.get(1).getTarget());
    }

    @Test
    public void amountsThatAreNotPositiveAreIgnored() {
        final Bounties bounties = ess.getBounties();
        bounties.add("Steve", BigDecimal.ZERO);
        bounties.add("Steve", new BigDecimal("-5"));

        assertEquals(0, bounties.get("Steve").compareTo(BigDecimal.ZERO));
        assertTrue(bounties.top().isEmpty());
    }
}
