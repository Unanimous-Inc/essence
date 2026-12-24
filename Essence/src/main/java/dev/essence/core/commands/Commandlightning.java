package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import com.google.common.collect.Lists;
import org.bukkit.Server;
import org.bukkit.entity.LightningStrike;

import java.util.Collections;
import java.util.List;

public class Commandlightning extends EssenceLoopCommand {
    public Commandlightning() {
        super("lightning");
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length == 0 || !sender.isAuthorized("essence.lightning.others")) {
            if (args.length > 0) {
                // A named target is not the sender's to smite: dropping the bolt at their own crosshair
                // looks to the sender as though the player they named had been struck.
                throw new TranslatableException("noPerm", "essence.lightning.others");
            }
            if (sender.isPlayer()) {
                sender.getPlayer().getWorld().strikeLightning(sender.getUser().getTargetBlock(600).getLocation());
                return;
            }
            throw new NotEnoughArgumentsException();
        }

        int power = 5;
        if (args.length > 1) {
            try {
                power = Integer.parseInt(args[1]);
            } catch (final NumberFormatException ex) {
                // A word that is not a number left power at 5, so the strike landed with the default damage and the
                // sender read a success line believing the figure they typed had been used.
                throw new NotEnoughArgumentsException(ex);
            }
        }
        final int finalPower = power;
        loopOnlinePlayersConsumer(server, sender, false, true, args[0], player -> {
            sender.sendTl("lightningUse", player.getDisplayName());
            final LightningStrike strike = player.getBase().getWorld().strikeLightningEffect(player.getBase().getLocation());

            if (!player.isGodModeEnabled()) {
                player.getBase().damage(finalPower, strike);
            }
            if (ess.getSettings().warnOnSmite()) {
                player.sendTl("lightningSmited");
            }
        });
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User matchUser, final String[] args) {
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final User user, final String commandLabel, final String[] args) {
        if (!user.isAuthorized("essence.lightning.others")) {
            // Can't use any params, including power
            return Collections.emptyList();
        } else {
            return super.getTabCompleteOptions(server, user, commandLabel, args);
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2) {
            return Lists.newArrayList("5");
        } else {
            return Collections.emptyList();
        }
    }
}
