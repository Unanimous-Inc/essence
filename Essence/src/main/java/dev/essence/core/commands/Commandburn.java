package dev.essence.core.commands;

import dev.essence.core.CommandSource;
import dev.essence.core.User;
import org.bukkit.Server;

import java.util.Collections;
import java.util.List;

public class Commandburn extends EssenceCommand {
    public Commandburn() {
        super("burn");
    }

    @Override
    protected void run(final Server server, final CommandSource sender, final String commandLabel, final String[] args) throws Exception {
        if (args.length != 2) {
            // A word past the duration used to be dropped in silence while the target was set alight, so the sender
            // believed the whole line they typed had been read.
            throw new NotEnoughArgumentsException();
        }

        final User user = getPlayer(server, sender, args, 0);
        final int seconds;
        try {
            seconds = Integer.parseInt(args[1]);
        } catch (final NumberFormatException ex) {
            // A duration that is not a number is the command's own argument refusal: the exception escaping to the
            // dispatcher logged a WARNING and filed a Sentry event for every typo.
            throw new NotEnoughArgumentsException(ex);
        }

        final int fireTicks = (int) Math.max(0L, Math.min((long) seconds * 20, Integer.MAX_VALUE));

        user.getBase().setFireTicks(fireTicks);
        // Report the duration the world was given: 214748365 seconds is 4294967300 ticks, which clamps into
        // the int range, so naming the request would name a burn nobody received.
        sender.sendTl("burnMsg", user.getDisplayName(), fireTicks / 20);
    }

    @Override
    protected List<String> getTabCompleteOptions(final Server server, final CommandSource sender, final String commandLabel, final String[] args) {
        if (args.length == 1) {
            return getPlayers(sender);
        } else if (args.length == 2) {
            return COMMON_DURATIONS;
        } else {
            return Collections.emptyList();
        }
    }
}
