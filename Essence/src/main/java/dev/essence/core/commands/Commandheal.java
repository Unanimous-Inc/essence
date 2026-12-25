package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent.RegainReason;
import org.bukkit.potion.PotionEffect;

import java.util.Collections;
import java.util.List;

public class Commandheal extends EssenceLoopCommand {
    public Commandheal() {
        super("heal");
    }

    @Override
    public void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (!user.isAuthorized("essence.heal.cooldown.bypass")) {
            user.healCooldown();
        }

        if (args.length > 0) {
            if (args.length != 1) {
                // A word past the target name used to be dropped in silence while the target was healed, so the
                // sender believed the whole line they typed had been read.
                throw new NotEnoughArgumentsException();
            }
            if (!user.isAuthorized("essence.heal.others")) {
                // Falling through healed the sender: a player who typed /heal SomeoneElse was healed themselves
                // and told nothing about the target the command was about. /ice refuses the same shape.
                throw new TranslatableException("noPerm", "essence.heal.others");
            }
            loopOnlinePlayers(server, user.getSource(), true, true, args[0], null);
            return;
        }

        updatePlayer(server, user.getSource(), user, args);
    }

    @Override
    public void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 1) {
            throw new NotEnoughArgumentsException();
        }

        loopOnlinePlayers(server, sender, true, true, args[0], null);
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User user, final String[] args) throws PlayerExemptException {
        try {
            final Player player = user.getBase();

            if (player.getHealth() == 0) {
                if (sender.isPlayer() && user.getBase().equals(sender.getPlayer())) {
                    throw new PlayerExemptException("healDead");
                }
                throw new PlayerExemptException("healDeadOther", user.getDisplayName());
            }

            final double amount = player.getMaxHealth() - player.getHealth();
            final EntityRegainHealthEvent erhe = new EntityRegainHealthEvent(player, amount, RegainReason.CUSTOM);
            ess.getServer().getPluginManager().callEvent(erhe);
            if (erhe.isCancelled()) {
                throw new QuietAbortException();
            }

            double newAmount = player.getHealth() + erhe.getAmount();
            if (newAmount > player.getMaxHealth()) {
                newAmount = player.getMaxHealth();
            }

            player.setHealth(newAmount);
            player.setFoodLevel(20);
            player.setFireTicks(0);
            player.setRemainingAir(player.getMaximumAir());
            user.sendTl("heal");
            if (ess.getSettings().isRemovingEffectsOnHeal()) {
                for (final PotionEffect effect : player.getActivePotionEffects()) {
                    player.removePotionEffect(effect.getType());
                }
            }
            if (!sender.isPlayer() || !user.getBase().equals(sender.getPlayer())) {
                sender.sendTl("healOther", user.getDisplayName());
            }
        } catch (final QuietAbortException e) {
            //Handle Quietly
        }
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.heal.others")) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();

        }
    }
}
