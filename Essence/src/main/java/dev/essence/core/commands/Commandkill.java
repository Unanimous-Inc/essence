package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.legacy.provider.DamageEventProvider;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent;

import java.util.Collections;
import java.util.List;

public class Commandkill extends EssenceLoopCommand {

    /** Set by a kill that landed, so a run in which nothing died ends by declining the gate's charge. */
    private boolean killedTarget;

    public Commandkill() {
        super("kill");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0) {
            throw new NotEnoughArgumentsException();
        }

        this.killedTarget = false;
        loopOnlinePlayers(server, sender, true, true, args[0], null);
        if (!this.killedTarget) {
            // A cancelled or exempt kill killed nobody: the staffer who paid for it paid for a death that never
            // happened, and the sentence they were shown says so. The price belongs to the run, so one kill anywhere
            // in the selector is enough to owe it once.
            throw new NoChargeException();
        }
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) throws PlayerExemptException {
        final Player matchPlayer = user.getBase();
        if (sender.isPlayer() && user.isAuthorized("essence.kill.exempt") && !ess.getUser(sender.getPlayer()).isAuthorized("essence.kill.force")) {
            throw new PlayerExemptException("killExempt", matchPlayer.getDisplayName());
        }
        final DamageEventProvider provider = ess.provider(DamageEventProvider.class);

        final EntityDamageEvent ede = provider.callDamageEvent(matchPlayer, sender.isPlayer() && sender.getPlayer().getName().equals(matchPlayer.getName()) ? EntityDamageEvent.DamageCause.SUICIDE : EntityDamageEvent.DamageCause.CUSTOM, Float.MAX_VALUE);
        if (ede.isCancelled() && sender.isPlayer() && !ess.getUser(sender.getPlayer()).isAuthorized("essence.kill.force")) {
            sender.sendTl("killCancelled", matchPlayer.getDisplayName());
            return;
        }
        ede.getEntity().setLastDamageCause(ede);
        matchPlayer.setHealth(0);
        this.killedTarget = true;
        sender.sendTl("kill", matchPlayer.getDisplayName());
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
