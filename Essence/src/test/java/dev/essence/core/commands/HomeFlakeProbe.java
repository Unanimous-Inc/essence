package dev.essence.core.commands;

import dev.essence.core.Essence;
import dev.essence.core.User;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

/**
 * TEMPORARY probe, not for commit: creates players (which fires the join flow and hands that player's user-data save
 * to the async pool) and mutates the same player's homes from the test thread, which is the interleaving
 * {@code HomeCommandsTest} performs. Paired with the ASYNC-PROBE in {@code Essence.runTaskAsynchronously}.
 */
public class HomeFlakeProbe {

    private static final int PLAYERS = 40;
    private static final int HOMES = 400;

    @Test
    public void mutateHomesWhileTheJoinSaveRuns() {
        final ServerMock server = MockBukkit.mock();
        final WorldMock world = server.addSimpleWorld("probeWorld");
        Essence.TESTING = true;
        final Essence ess = MockBukkit.load(Essence.class);
        for (int i = 0; i < PLAYERS; i++) {
            final PlayerMock player = server.addPlayer("Racer" + i);
            final User user = ess.getUser(player);
            for (int h = 0; h < HOMES; h++) {
                user.setHome("h" + h, new Location(world, h + 0.5, 64.0, 4.5));
            }
            if (i % 10 == 9) {
                user.reloadConfig();
                System.out.println("PROBE player " + i + " done, relicensed homes: " + user.getHomes().size());
            }
        }
        final long deadline = System.currentTimeMillis() + 10000L;
        while (System.currentTimeMillis() < deadline
                && (server.getScheduler().getNumberOfQueuedAsyncTasks() > 0
                        || !server.getScheduler().getActiveWorkers().isEmpty())) {
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        MockBukkit.unmock();
        Essence.TESTING = false;
        System.out.println("PROBE finished");
    }
}
