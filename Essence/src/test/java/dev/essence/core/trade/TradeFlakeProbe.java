package dev.essence.core.trade;

import dev.essence.core.Essence;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

/**
 * TEMPORARY probe, not for commit: replays the shape of {@link TradeManagerTest}'s lifecycle many times in one
 * JVM and prints the full cause stack of any async task failure MockBukkit re-throws at teardown.
 */
public class TradeFlakeProbe {

    private static final int ITERATIONS = 120;

    @Test
    public void repeatTeardownUntilAnAsyncTaskFails() throws Exception {
        int failures = 0;
        final long started = System.currentTimeMillis();
        for (int i = 0; i < ITERATIONS; i++) {
            final ServerMock server = MockBukkit.mock();
            Essence.TESTING = true;
            final Essence ess = MockBukkit.load(Essence.class);
            final TradeManager trades = ess.getTrades();
            final PlayerMock steve = server.addPlayer("Steve" + i);
            final PlayerMock alex = server.addPlayer("Alex" + i);
            try {
                steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 3));
                alex.getInventory().setItem(0, new ItemStack(Material.EMERALD, 2));
                trades.request(steve, alex);
                trades.accept(alex, null);
                final TradeSession session = trades.sessionOf(steve);
                if (session != null) {
                    final ItemStack offered = steve.getInventory().getItem(0);
                    steve.getInventory().setItem(0, null);
                    session.getInventory().setItem(TradeSession.FIRST_OFFER_START, offered);
                    trades.confirm(session, steve);
                    trades.confirm(session, alex);
                }
                ess.getUser(alex).setIgnoredPlayer(ess.getUser(steve), true);
                ess.getUser(alex).setIgnoredPlayer(ess.getUser(steve), false);
                steve.disconnect();
                alex.disconnect();
            } catch (final Exception e) {
                System.out.println("PROBE flow failure on iteration " + i);
                e.printStackTrace(System.out);
            }
            try {
                MockBukkit.unmock();
            } catch (final Exception e) {
                failures++;
                System.out.println("PROBE async failure on iteration " + i + ": " + e);
                for (Throwable t = e; t != null; t = t.getCause()) {
                    t.printStackTrace(System.out);
                }
            }
            if (MockBukkit.isMocked()) {
                try {
                    MockBukkit.unmock();
                } catch (final Exception e) {
                    System.out.println("PROBE second unmock also failed: " + e);
                }
            }
            if ((i + 1) % 20 == 0) {
                System.out.println("PROBE at " + (i + 1) + " iterations, failures so far: " + failures
                        + ", elapsed ms: " + (System.currentTimeMillis() - started));
            }
        }
        Essence.TESTING = false;
        System.out.println("PROBE finished " + ITERATIONS + " iterations, async failures: " + failures
                + ", elapsed ms: " + (System.currentTimeMillis() - started));
    }
}
