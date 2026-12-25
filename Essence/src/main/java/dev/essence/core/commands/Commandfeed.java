package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import dev.essence.legacy.api.TranslatableException;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.FoodLevelChangeEvent;

import java.util.Collections;
import java.util.List;

public class Commandfeed extends EssenceLoopCommand {
    public Commandfeed() {
        super("feed");
    }

    @Override
    protected void run(final Server server, final User user, final String commandLabel, final String[] args) throws Exception {
        if (!user.isAuthorized("essence.feed.cooldown.bypass")) {
            user.healCooldown();
        }

        if (args.length > 0) {
            if (args.length != 1) {
                // A word past the target name used to be dropped in silence while the target was fed, so the sender
                // believed the whole line they typed had been read.
                throw new NotEnoughArgumentsException();
            }
            if (!user.isAuthorized("essence.feed.others")) {
                // Falling through fed the sender: a player who typed /feed SomeoneElse was fed themselves and told
                // nothing about the target the command was about.
                throw new TranslatableException("noPerm", "essence.feed.others");
            }
            loopOnlinePlayers(server, user.getSource(), true, true, args[0], null);
            return;
        }

        feedPlayer(user.getBase());
        user.sendTl("feed");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 1) {
            throw new NotEnoughArgumentsException();
        }

        loopOnlinePlayers(server, sender, true, true, args[0], null);
    }

    @Override
    protected void updatePlayer(final Server server, final CommandSource sender, final User player, final String[] args) throws PlayerExemptException {
        try {
            feedPlayer(player.getBase());
            // The staffer is answered below; the player this happened to was answered nothing at all until here. A
            // feed that changes nothing visible (an already-full player) left them with no word and no evidence.
            player.sendTl("feed");
            sender.sendTl("feedOther", player.getDisplayName());
        } catch (final QuietAbortException e) {
            //Handle Quietly
        }
    }

    private void feedPlayer(final Player player) throws QuietAbortException {
        final int amount = 30;

        final FoodLevelChangeEvent flce = new FoodLevelChangeEvent(player, amount);
        ess.getServer().getPluginManager().callEvent(flce);
        if (flce.isCancelled()) {
            throw new QuietAbortException();
        }

        player.setFoodLevel(Math.min(flce.getFoodLevel(), 20));
        player.setSaturation(10);
        player.setExhaustion(0F);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1 && sender.isAuthorized("essence.feed.others")) {
            return getPlayers(sender);
        } else {
            return Collections.emptyList();
        }
    }
}
