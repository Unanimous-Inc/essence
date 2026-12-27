package dev.essence.core;

import dev.essence.core.modules.CoreModule;
import dev.essence.core.monitoring.SentryReporter;
import dev.essence.legacy.api.IEssence;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.logging.Level;

public class EssenceTimer implements Runnable {
    private final transient IEssence ess;
    private final LinkedList<Double> history = new LinkedList<>();
    @SuppressWarnings("FieldCanBeLocal")
    private final long maxTime = 10 * 1000000;
    @SuppressWarnings("FieldCanBeLocal")
    private final long tickInterval = 50;
    private transient long lastPoll = System.nanoTime();
    private int cursor = 0;

    EssenceTimer(final IEssence ess) {
        this.ess = ess;
        history.add(20d);
    }

    @Override
    public void run() {
        // Ends an expired crash-reporting window so its dropped count is reported even when the next crash never
        // comes; a running window makes this a no-op.
        SentryReporter.tick();
        final long startTime = System.nanoTime();
        final long currentTime = System.currentTimeMillis();
        long timeSpent = (startTime - lastPoll) / 1000;
        if (timeSpent == 0) {
            timeSpent = 1;
        }
        if (history.size() > 10) {
            history.remove();
        }
        final double tps = tickInterval * 1000000.0 / timeSpent;
        if (tps <= 21) {
            history.add(tps);
        }
        lastPoll = startTime;
        // The players are snapshotted so that a kick from checkActivity cannot change the list under the loop, and
        // so the cursor indexes the same order on every pass. A pass stops once it has spent its budget, and the
        // next one resumes at the following player rather than at the first, so every online player is reached
        // within one cycle of the list however many players the server carries: a pass that restarted at the top
        // could spend every run on the players it reached last time and leave a mute or a jail sentence past its
        // term. Activity and expire checks share the pass, so a player's expiry is applied to the same User that
        // was just stamped instead of to whatever the user map resolves for them a moment later.
        final boolean afkModuleOn = this.moduleEnabled(CoreModule.AFK);
        final boolean moderationModuleOn = this.moduleEnabled(CoreModule.MODERATION);
        final boolean jailsModuleOn = this.moduleEnabled(CoreModule.JAILS);
        final boolean timedRanksOn = this.moduleEnabled(CoreModule.TIMEDRANKS);
        final List<Player> players = new ArrayList<>(ess.getOnlinePlayers());
        final int playerCount = players.size();
        int visited = 0;
        for (int offset = 0; offset < playerCount; offset++) {
            if (visited > 0 && System.nanoTime() - startTime > maxTime) {
                break;
            }
            final Player player = players.get((cursor + offset) % playerCount);
            visited++;
            try {
                final User user = ess.getUser(player);
                user.setLastOnlineActivity(currentTime);
                if (afkModuleOn) {
                    user.checkActivity();
                }
                if (moderationModuleOn) {
                    user.checkMuteTimeout(currentTime);
                }
                if (jailsModuleOn) {
                    user.checkJailTimeout(currentTime);
                }
                if (timedRanksOn) {
                    ((Essence) this.ess).getTimedRanks().expireDue(user.getUUID(), currentTime);
                }
                user.resetInvulnerabilityAfterTeleport();
            } catch (final Exception e) {
                ess.getLogger().log(Level.WARNING, "EssenceTimer Error:", e);
                SentryReporter.capture(e, "timer");
            }
        }
        cursor = playerCount == 0 ? 0 : (cursor + visited) % playerCount;
    }

    public double getAverageTPS() {
        double avg = 0;
        for (final Double f : history) {
            if (f != null) {
                avg += f;
            }
        }
        return avg / history.size();
    }

    private boolean moduleEnabled(final CoreModule module) {
        return ((Essence) this.ess).getModules().isEnabled(module);
    }
}
